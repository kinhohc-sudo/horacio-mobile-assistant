package com.gbdstudio.horacio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Per-session XiaoZhi vision bridge, modelled after Olivia's MCP flow.
 * A user must explicitly select a photo; there is no background camera capture.
 * The vision URL/token are ephemeral capabilities advertised by the XiaoZhi
 * server in MCP initialize and are never persisted or written to logs.
 */
class XiaoZhiPhotoVision(
    private val context: Context,
    private val deviceId: String,
    private val clientId: String,
) {
    private val http = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(35, TimeUnit.SECONDS).build()
    @Volatile private var endpoint: String = ""
    @Volatile private var token: String = ""
    @Volatile private var photo: ByteArray? = null

    @Synchronized fun attach(uri: Uri) {
        val raw = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                require(out.size() + n <= MAX_SOURCE_BYTES) { "PHOTO_TOO_LARGE" }
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } ?: error("PHOTO_UNAVAILABLE")
        photo = try { toJpeg(raw) } finally { raw.fill(0) }
    }

    fun hasPhoto(): Boolean = photo != null
    fun hasCapability(): Boolean = endpoint.isNotBlank() && token.isNotBlank()

    @Synchronized fun clear() { photo?.fill(0); photo = null; endpoint = ""; token = "" }
    @Synchronized fun resetCapability() { endpoint = ""; token = "" }

    /** Capture only the ephemeral vision capability sent by this live session. */
    fun observe(payload: JSONObject) {
        if (payload.optString("method") != "initialize") return
        val capability = payload.optJSONObject("params")?.optJSONObject("capabilities")?.optJSONObject("vision")
        val rawUrl = capability?.optString("url").orEmpty()
        val rawToken = capability?.optString("token").orEmpty()
        if (rawUrl.isBlank() || rawToken.isBlank()) { endpoint = ""; token = ""; return }
        val parsed = VisionEndpointPolicy.validate(rawUrl)
        endpoint = parsed
        token = rawToken.removePrefix("Bearer ").trim()
    }

    fun decorate(request: JSONObject, response: JSONObject): JSONObject {
        if (request.optString("method") != "tools/list" || !hasCapability()) return response
        val result = response.optJSONObject("result") ?: return response
        val tools = result.optJSONArray("tools") ?: JSONArray().also { result.put("tools", it) }
        if ((0 until tools.length()).none { tools.optJSONObject(it)?.optString("name") == TOOL_NAME }) {
            tools.put(JSONObject()
                .put("name", TOOL_NAME)
                .put("description", "Analisa a foto que a pessoa escolheu explicitamente neste celular. Use quando perguntarem sobre a foto. Se nenhuma foto foi escolhida, explique que a pessoa precisa anexar uma primeiro; não alegue ver a câmera ao vivo.")
                .put("inputSchema", JSONObject()
                    .put("type", "object").put("additionalProperties", false)
                    .put("required", JSONArray().put("question"))
                    .put("properties", JSONObject().put("question", JSONObject().put("type", "string").put("minLength", 3).put("maxLength", 1200)))))
        }
        return response
    }

    /** Returns true if this MCP tool call was consumed; callback receives the JSON-RPC payload. */
    fun handle(request: JSONObject, sessionId: String, callback: (JSONObject) -> Unit): Boolean {
        if (request.optString("method") != "tools/call") return false
        val params = request.optJSONObject("params") ?: return false
        if (params.optString("name") != TOOL_NAME) return false
        val id = request.opt("id") ?: return true
        val args = params.optJSONObject("arguments") ?: JSONObject()
        val question = args.optString("question").trim()
        val image = synchronized(this) { photo.also { photo = null } }
        if (question.length !in 3..1200 || image == null || !hasCapability()) {
            val reason = when {
                question.length !in 3..1200 -> "A pergunta sobre a foto está vazia ou longa demais."
                image == null -> "Nenhuma foto foi anexada. Peça para a pessoa escolher uma foto primeiro."
                else -> "O servidor XiaoZhi não anunciou visão para esta sessão."
            }
            image?.fill(0)
            callback(rpc(id, reason, true))
            return true
        }
        val url = endpoint
        val auth = token
        Thread({
            val result = try {
                val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("question", question)
                    .addFormDataPart("file", "camera.jpg", image.toRequestBody("image/jpeg".toMediaType()))
                    .build()
                val req = Request.Builder().url(url).post(body)
                    .header("Authorization", "Bearer $auth")
                    .header("Device-Id", deviceId).header("Client-Id", clientId)
                    .header("User-Agent", "horacio-android/0.1").build()
                http.newCall(req).execute().use { response ->
                    val bodyText = response.body?.byteStream()?.use { stream ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(4096)
                        while (true) {
                            val n = stream.read(buffer)
                            if (n < 0) break
                            require(out.size() + n <= MAX_RESPONSE_BYTES) { "VISION_RESPONSE_TOO_LARGE" }
                            out.write(buffer, 0, n)
                        }
                        out.toByteArray().toString(Charsets.UTF_8)
                    }.orEmpty()
                    val text = bodyText
                    check(response.isSuccessful) { "VISION_HTTP_${response.code}: $text" }
                    val description = runCatching { JSONObject(text).optString("text").takeIf(String::isNotBlank) }.getOrNull() ?: text
                    rpc(id, description, false)
                }
            } catch (e: Exception) { rpc(id, "Não consegui analisar a foto nesta sessão (${e.message?.take(180) ?: "erro de rede"}).", true) }
            finally { image.fill(0) }
            callback(result)
        }, "horacio-xiaozhi-vision").start()
        return true
    }

    private fun rpc(id: Any, text: String, error: Boolean) = JSONObject()
        .put("jsonrpc", "2.0").put("id", id)
        .put("result", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
            .put("isError", error))

    private fun toJpeg(bytes: ByteArray): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "PHOTO_FORMAT_UNSUPPORTED" }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("PHOTO_DECODE_FAILED")
        return try {
            val output = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 84, output)) { "PHOTO_ENCODE_FAILED" }
            require(output.size() <= MAX_JPEG_BYTES) { "PHOTO_TOO_LARGE" }
            output.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    companion object {
        const val TOOL_NAME = "self.camera.take_photo"
        private const val MAX_SOURCE_BYTES = 12 * 1024 * 1024
        private const val MAX_JPEG_BYTES = 4 * 1024 * 1024
        private const val MAX_RESPONSE_BYTES = 32 * 1024
    }
}

/** Strict allowlist for server-advertised upload URLs; rejects URL tricks and redirects. */
internal object VisionEndpointPolicy {
    private val allowedHosts = setOf("api.xiaozhi.me", "xiaozhi.me", "www.xiaozhi.me")

    fun validate(rawUrl: String): String {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: error("VISION_URL_INVALID")
        val scheme = uri.scheme?.lowercase()
        require(scheme == "https" || scheme == "http") { "VISION_URL_INVALID" }
        require(uri.isAbsolute && uri.rawUserInfo == null && uri.port == -1 && uri.rawQuery == null && uri.rawFragment == null) {
            "VISION_URL_INVALID"
        }
        val host = uri.host?.lowercase() ?: error("VISION_URL_INVALID")
        require(host in allowedHosts) { "VISION_HOST_NOT_ALLOWED" }
        val path = uri.rawPath.orEmpty()
        require('%' !in path && path.endsWith("/vision/explain") && !path.split('/').contains("..")) {
            "VISION_PATH_NOT_ALLOWED"
        }
        return if (scheme == "http") rawUrl.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://") else rawUrl
    }
}
