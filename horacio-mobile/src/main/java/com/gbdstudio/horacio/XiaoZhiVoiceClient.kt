package com.gbdstudio.horacio

import android.content.Context
import android.net.Uri
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString
import okio.Buffer
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean
import java.text.Normalizer

data class VoiceEvent(val type: String, val value: String = "", val activated: Boolean = false, val turn: Long = 0)

/** XiaoZhi conversation transport for Horácio; no local Central or Guardian control tools. */
class XiaoZhiVoiceClient(context: Context, private val event: (VoiceEvent) -> Unit) {
    private val identity = XiaoZhiIdentity(context.applicationContext)
    private val config = identity.load()

    private val timing = VoiceTiming(context.applicationContext)
    private val continuity = ConversationContinuity(context.applicationContext)
    private val horacioTools = HoracioMcpTools(context.applicationContext, config)
    private val controls = Executors.newSingleThreadScheduledExecutor()
    private val photoVision = XiaoZhiPhotoVision(context.applicationContext, config.getString("device_id"), config.getString("client_id"))
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS).build()
    private val gate = VoiceGate()
    private val connectionEpoch = AtomicLong()
    private val queuedPackets = AtomicInteger()
    private val audio = XiaoZhiAudio { work { fail("Falha no áudio; reconecte para tentar novamente.") } }
    fun avatarMouthLevel(): Int = audio.mouthLevel()
    fun photoReady(): Boolean = photoVision.hasPhoto()
    fun attachPhoto(uri: Uri) = work {
        runCatching { photoVision.attach(uri) }
            .onSuccess { event(VoiceEvent("photo", "prepared")); event(VoiceEvent("notice", "Foto preparada. Pergunte ao Horácio sobre ela na conversa.")) }
            .onFailure { event(VoiceEvent("photo", "failed")); event(VoiceEvent("notice", "Não consegui preparar essa foto. Escolha outra imagem menor.")) }
    }
    @Volatile private var socket: WebSocket? = null
    @Volatile private var disposed = false
    private var outputRate = 24000
    private var outputFrameMs = 60
    private var reconnectAttempt = 0
    @Volatile private var automatic = false
    private var pendingText: String? = null
    private var sleepAfterReply = false
    private var connectedAt = 0L
    private val speechUploaded = AtomicBoolean(false)
    @Volatile private var memoryWriteAllowed = false
    @Volatile private var memoryDeleteAllowed = false
    @Volatile private var consoleMemoryReviewAllowed = false

    private fun mode() = event(VoiceEvent("mode", if (automatic) "on" else "off"))

    private fun state() = event(VoiceEvent("state", gate.phase.name))
    private fun work(action: () -> Unit) {
        if (disposed) return
        try {
            controls.execute { if (!disposed) try { action() } catch (_: Exception) { fail("Operação falhou. Confira ativação, perfil e áudio.") } }
        } catch (_: RejectedExecutionException) { /* activity already disposed */ }
    }
    fun status() = work {
        event(VoiceEvent("enrollment", config.optJSONObject("activation")?.optString("code").orEmpty(), config.optBoolean("activated")))
        event(VoiceEvent("profile", if (config.optBoolean("profile_confirmed")) "confirmed" else "pending"))
        state()
    }
    fun enroll() = work {
        closeSession()
        val payload = JSONObject().put("application", JSONObject().put("version", "2.1.2").put("elf_sha256", "software-client"))
            .put("board", JSONObject().put("type", "horacio-android").put("name", "horacio-android").put("mac", config.getString("device_id")))
        val request = Request.Builder().url("https://api.tenclass.net/xiaozhi/ota/")
            .header("Device-Id", config.getString("device_id")).header("Client-Id", config.getString("client_id"))
            .header("Accept-Language", "pt-BR").header("User-Agent", "horacio-android/0.1")
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(request).execute().use { response ->
            check(response.code == 200) { "ENROLLMENT_FAILED" }
            val source = response.body!!.source()
            val buffer = Buffer()
            while (buffer.size < 65537 && source.read(buffer, minOf(4096, 65537 - buffer.size)) != -1L) { }
            val bytes = buffer.readByteArray()
            check(bytes.size <= 65536)
            val data = JSONObject(String(bytes, Charsets.UTF_8))
            val ws = data.optJSONObject("websocket")
            if (ws != null) {
                val url = ws.optString("url")
                if (url.isNotBlank()) { validateUrl(url); config.put("url", url) }
                val token = ws.optString("token")
                if (token.isNotBlank()) config.put("token", token)
            }
            val activation = data.optJSONObject("activation")
            config.put("activation", activation ?: JSONObject())
            config.put("activated", activation == null && config.optString("token").isNotBlank())
            identity.save(config)
            event(VoiceEvent("enrollment", activation?.optString("code").orEmpty(), config.optBoolean("activated")))
        }
        // Firmware/mqtt fields intentionally ignored.
    }
    fun confirmProfile(confirmed: Boolean) = work { config.put("profile_confirmed", confirmed); identity.save(config) }

    fun gatewayConfigured(): Boolean = config.optString("horacio_gateway_url").isNotBlank() && config.optString("horacio_gateway_token").isNotBlank()
    fun gatewayUrl(): String = config.optString("horacio_gateway_url")
    fun centralGatewayConfigured(): Boolean = config.optString("central_gateway_url").isNotBlank() && config.optString("central_gateway_token").isNotBlank()
    fun centralGatewayUrl(): String = config.optString("central_gateway_url")
    fun configureCentralGateway(rawUrl: String, rawToken: String) = work {
        runCatching {
            val url = rawUrl.trim().trimEnd('/')
            val uri = runCatching { java.net.URI(url) }.getOrNull() ?: error("Endereço da Central inválido.")
            require(uri.scheme == "http" && uri.host?.lowercase()?.endsWith(".ts.net") == true &&
                uri.port == 41840 && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
                uri.rawPath.orEmpty() in listOf("", "/")) {
                "Use o endereço privado da Central Lilo pela rede Tailscale."
            }
            val token = rawToken.trim().ifBlank { config.optString("central_gateway_token") }
            require(token.matches(Regex("[A-Za-z0-9_-]{32,256}"))) { "O token da Central parece inválido." }
            config.put("central_gateway_url", url).put("central_gateway_token", token)
            identity.save(config)
        }.onSuccess { event(VoiceEvent("central_gateway_configured", "saved")) }
            .onFailure { event(VoiceEvent("central_gateway_error", it.message ?: "Não consegui salvar a conexão com a Central.")) }
    }
    fun configureGateway(rawUrl: String, rawToken: String) = work {
        runCatching {
            val url = rawUrl.trim().trimEnd('/')
            val uri = runCatching { java.net.URI(url) }.getOrNull() ?: error("Endereço inválido.")
            require(uri.scheme == "https" && uri.host?.lowercase()?.endsWith(".workers.dev") == true &&
                uri.rawUserInfo == null && uri.port == -1 && uri.rawQuery == null && uri.rawFragment == null && uri.rawPath.orEmpty() in listOf("", "/")) {
                "Use o endereço HTTPS base do Worker próprio do Horácio."
            }
            // Preserve the already encrypted Worker credential when only changing its endpoint.
            val token = rawToken.trim().ifBlank { config.optString("horacio_gateway_token") }
            require(token.length in 24..512 && token.none { it.isWhitespace() }) { "O token do Worker parece inválido." }
            config.put("horacio_gateway_url", url).put("horacio_gateway_token", token)
            identity.save(config)
        }.onSuccess { event(VoiceEvent("gateway_configured", "saved")) }
            .onFailure { event(VoiceEvent("gateway_error", it.message ?: "Não consegui salvar o Worker.")) }
    }

    private fun validateUrl(url: String) {
        val uri = Uri.parse(url)
        check(uri.scheme == "wss" && uri.host in listOf("api.tenclass.net", "api.xiaozhi.me") &&
            uri.port in listOf(-1, 443) && uri.userInfo == null && uri.query == null && uri.fragment == null) { "UNAUTHORIZED_SERVER" }
    }

    fun connect() = work { automatic = false; mode(); reconnectAttempt = 0; connectNow() }
    fun prepare() = work {
        if (config.optBoolean("activated") && config.optBoolean("profile_confirmed") &&
            gate.phase in listOf(VoiceGate.Phase.DISCONNECTED, VoiceGate.Phase.ERROR)) {
            timing.reset(); timing.mark("foreground_prepare")
            reconnectAttempt = 0
            connectNow() // Transport only. No capture, audio or generation request.
        }
    }
    fun toggleConversation() = work {
        if (automatic) { closeSession(); return@work }
        automatic = true; pendingText = null; reconnectAttempt = 0; mode()
        timing.mark("first_tap")
        if (gate.phase == VoiceGate.Phase.IDLE) beginAutomatic()
        else if (gate.phase != VoiceGate.Phase.CONNECTING) connectNow()
    }
    fun sendText(text: String) = work {
        if (!textInputSupported()) { event(VoiceEvent("notice", "Não enviei: o servidor atual recusou mensagens escritas por este canal. A conversa por voz continua disponível.")); return@work }
        val clean = text.trim().take(2000)
        if (clean.isBlank()) return@work
        automatic = false; mode()
        check(gate.phase in listOf(VoiceGate.Phase.IDLE, VoiceGate.Phase.DISCONNECTED, VoiceGate.Phase.ERROR)) { "SESSION_BUSY" }
        pendingText = clean
        if (gate.phase == VoiceGate.Phase.IDLE) beginText() else connectNow()
    }
    fun textInputSupported() = config.optBoolean("text_input_supported", false)
    private fun beginText() {
        val text = pendingText ?: return
        pendingText = null
        gate.listen(); gate.inputDone()
        event(VoiceEvent("user", text, turn = gate.generation))
        updateMemoryIntent(text)
        // Prepare the backend listen session without opening the microphone.
        send("listen", JSONObject().put("state", "start").put("mode", "manual"))
        send("listen", JSONObject().put("state", "detect").put("text", text).put("source", "text"))
        responseTimeout(gate.generation); state()
    }
    private fun connectNow() {
        check(config.optBoolean("activated") && config.optBoolean("profile_confirmed")) { "PROFILE_ACTIVATION_REQUIRED" }
        audio.checkEncoder()
        timing.mark("connection_requested")
        closeSession(keepConversation = true)
        runCatching { continuity.begin() }
        connectedAt = System.nanoTime()
        val epoch = connectionEpoch.incrementAndGet()
        gate.connecting(); state()
        val url = config.getString("url"); validateUrl(url)
        val request = Request.Builder().url(url).header("Authorization", "Bearer ${config.getString("token")}")
            .header("Protocol-Version", "1").header("Device-Id", config.getString("device_id"))
            .header("Client-Id", config.getString("client_id")).build()
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (epoch != connectionEpoch.get()) { webSocket.close(1000, "stale"); return }
                timing.mark("websocket_open")
                webSocket.send(JSONObject().put("type", "hello").put("version", 1).put("transport", "websocket")
                    .put("features", JSONObject().put("mcp", true)).put("audio_params", JSONObject()
                        .put("format", "opus").put("sample_rate", 16000).put("channels", 1).put("frame_duration", 20)).toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.length > 65536) { work { fail("Mensagem excedeu o limite.") }; return }
                work { if (epoch == connectionEpoch.get()) handle(JSONObject(text)) }
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (epoch != connectionEpoch.get()) return
                if (queuedPackets.incrementAndGet() > 2048) { queuedPackets.decrementAndGet(); work { fail("Fila de áudio excedeu o limite.") }; return }
                work {
                    try { if (epoch == connectionEpoch.get() && gate.acceptsPacket()) audio.packet(bytes.toByteArray()) }
                    finally { queuedPackets.decrementAndGet() }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { lost(epoch, true) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { lost(epoch, false) }
        })
        controls.schedule({ if (!disposed && epoch == connectionEpoch.get() && gate.phase == VoiceGate.Phase.CONNECTING) fail("Servidor não confirmou a sessão em 10 segundos.") }, 10, TimeUnit.SECONDS)
    }
    private fun lost(epoch: Long, retry: Boolean) = work {
        if (epoch != connectionEpoch.get()) return@work
        if (System.nanoTime() - connectedAt > 60_000_000_000L) reconnectAttempt = 0
        val recover = automatic || pendingText != null || (retry && gate.requested)
        closeSession(keepConversation = true)
        event(VoiceEvent("notice", "Conexão encerrada. Contexto anterior não confirmado."))
        if (recover && reconnectAttempt < 3) {
            val delay = 1L shl reconnectAttempt++
            val expected = connectionEpoch.get()
            controls.schedule({ if (!disposed && expected == connectionEpoch.get()) runCatching { connectNow() }.onFailure { fail("Reconexão indisponível.") } }, delay, TimeUnit.SECONDS)
        } else { automatic = false; pendingText = null; mode() }
    }

    private fun send(type: String, fields: JSONObject = JSONObject()) {
        fields.put("type", type).put("session_id", gate.session ?: throw IllegalStateException("NO_SESSION"))
        check(socket?.send(fields.toString()) == true) { "SEND_FAILED" }
    }
    fun listen() = work {
        automatic = false; mode()
        val epoch = gate.listen()
        send("listen", JSONObject().put("state", "start").put("mode", "manual")); state()
        speechUploaded.set(true)
        audio.startCapture(allowed = { gate.acceptsCapture(epoch) }, send = { packet -> upload(packet) })
    }
    private fun upload(packet: ByteArray) {
        val ws = socket ?: throw IllegalStateException("NO_SOCKET")
        check(ws.queueSize() < 256_000 && ws.send(packet.toByteString())) { "AUDIO_UPLOAD_STALLED" }
        timing.mark("first_opus_queued")
    }
    private fun beginAutomatic() {
        if (!automatic || gate.phase != VoiceGate.Phase.IDLE) return
        val epoch = gate.listen(); speechUploaded.set(false)
        val detector = SpeechTurnDetector()
        state()
        timing.mark("capture_requested")
        audio.startCapture(allowed = { automatic && gate.acceptsCapture(epoch) },
            send = { packet -> if (speechUploaded.get() && gate.requested) upload(packet) },
            selectFrames = { pcm ->
                if (!automatic || !gate.acceptsCapture(epoch)) emptyList() else {
                    timing.mark("first_pcm")
                    val decision = detector.accept(pcm)
                    if (decision.started) {
                        timing.mark("speech_onset")
                        // This precedes encoding/upload on this same microphone thread.
                        send("listen", JSONObject().put("state", "start").put("mode", "manual"))
                        speechUploaded.set(true)
                    }
                    if (decision.ended) work { if (automatic && gate.acceptsCapture(epoch)) sendInputNow() }
                    decision.frames
                }
            })
    }
    fun sendInput() = work { sendInputNow() }
    private fun sendInputNow() {
        if (gate.phase != VoiceGate.Phase.LISTENING) return
        audio.stopCapture()
        if (!speechUploaded.get()) { gate.abort(); state(); resumeAutomatic(); return }
        gate.inputDone(); send("listen", JSONObject().put("state", "stop")); responseTimeout(gate.generation); state()
        timing.mark("first_listen_stop")
    }
    private fun responseTimeout(epoch: Long) {
        controls.schedule({ if (!disposed && gate.generation == epoch && gate.phase == VoiceGate.Phase.THINKING) {
            automatic = false; mode(); gate.abort(); audio.close()
            runCatching { send("abort", JSONObject().put("reason", "user_interruption")) }
            state(); event(VoiceEvent("notice", "Não veio uma resposta. Toque no microfone para tentar de novo."))
        } }, 60, TimeUnit.SECONDS)
    }
    private fun resumeAutomatic() {
        val epoch = gate.generation
        controls.schedule({ if (!disposed && automatic && gate.generation == epoch && gate.phase == VoiceGate.Phase.IDLE) {
            runCatching { beginAutomatic() }.onFailure { fail("Não consegui reabrir o microfone.") }
        } }, 350, TimeUnit.MILLISECONDS)
    }
    fun interrupt() = work {
        gate.abort(); audio.close()
        if (gate.session != null) send("abort", JSONObject().put("reason", "user_interruption"))
        state()
        resumeAutomatic()
    }
    fun sleep() = work { reconnectAttempt = 3; closeSession() }
    private fun handle(data: JSONObject) {
        val type = data.optString("type")
        val id = data.optString("session_id").takeIf { it.isNotBlank() }
        if (type != "hello" && id != null && id != gate.session) return
        when (type) {
            "hello" -> {
                timing.mark("server_hello")
                val params = data.optJSONObject("audio_params") ?: JSONObject()
                check(data.optString("transport") == "websocket" && params.optString("format", "opus") == "opus" && params.optInt("channels", 1) == 1)
                outputRate = params.optInt("sample_rate", 24000); outputFrameMs = params.optInt("frame_duration", 60)
                check(outputRate in listOf(8000, 12000, 16000, 24000, 48000) && outputFrameMs in listOf(20, 40, 60))
                gate.hello(data.getString("session_id")); connectedAt = System.nanoTime(); state()
                if (pendingText != null) beginText() else if (automatic) beginAutomatic()
            }
            "stt" -> if (gate.requested) {
                timing.mark("stt_received")
                audio.stopCapture(); gate.inputDone()
                val text = data.optString("text").take(2000)
                updateMemoryIntent(text)
                runCatching { continuity.record("user", text) }
                runCatching {
                    HoracioMemoryRules.automaticCandidate(text)?.let { candidate ->
                        if (horacioTools.rememberAutomatically(candidate)) event(VoiceEvent("memory_auto_saved", "saved"))
                    }
                }
                event(VoiceEvent("user", text, turn = gate.generation))
                if (automatic && isStandby(text)) {
                    runCatching { send("abort", JSONObject().put("reason", "user_interruption")) }
                    closeSession(); event(VoiceEvent("notice", "Tudo bem. Toque no microfone quando quiser conversar."))
                } else { responseTimeout(gate.generation); state() }
            }
            "tts" -> when (data.optString("state")) {
                "start" -> if (gate.startTts(id)) {
                    timing.mark("tts_start")
                    audio.stopCapture()
                    val epoch = gate.generation
                    audio.startPlayback(outputRate, outputFrameMs) { work {
                        gate.played(epoch); reconnectAttempt = 0; state()
                        if (sleepAfterReply) closeSession() else resumeAutomatic()
                    } }
                    state()
                }
                "stop" -> { runCatching { continuity.finishReply() }; if (gate.acceptsPacket()) audio.finishPlayback() }
                "sentence_start" -> if (gate.requested) { val text = data.optString("text").take(2000); runCatching { continuity.record("assistant", text) }; event(VoiceEvent("assistant", text, turn = gate.generation)) }
            }
            "llm" -> event(VoiceEvent("emotion", data.optString("emotion").take(24)))
            "mcp" -> if (gate.session != null) {
                val payload = data.optJSONObject("payload")
                if(payload!=null) {
                  val epoch=connectionEpoch.get()
                  photoVision.observe(payload)
                  val handledVision=photoVision.handle(payload, gate.session!!) { response -> work { if(epoch==connectionEpoch.get()&&gate.session!=null)send("mcp",JSONObject().put("payload",response)) } }
                  if (handledVision) { event(VoiceEvent("photo", "sent")); return }
                  val handledHoracioTool = horacioTools.handle(payload, memoryWriteAllowed, memoryDeleteAllowed, consoleMemoryReviewAllowed) { response -> work {
                      if (epoch == connectionEpoch.get() && gate.session != null) send("mcp", JSONObject().put("payload", response))
                  } }
                  if (payload.optJSONObject("params")?.optString("name") == HoracioMcpTools.REMEMBER) memoryWriteAllowed = false
                  if (payload.optJSONObject("params")?.optString("name") == HoracioMcpTools.FORGET) memoryDeleteAllowed = false
                  if (payload.optJSONObject("params")?.optString("name") == HoracioMcpTools.IMPORT_REVIEWED) consoleMemoryReviewAllowed = false
                  val toolName = payload.optJSONObject("params")?.optString("name")
                  val toolArgs = payload.optJSONObject("params")?.optJSONObject("arguments")
                  if ((toolName == HoracioMcpTools.CENTRAL_KNOWLEDGE && toolArgs?.optString("action") == "remember") ||
                      (toolName == HoracioMcpTools.CENTRAL_DIARY && toolArgs?.optString("action") == "record")) memoryWriteAllowed = false
                  if (handledHoracioTool) return
                  val method = payload.optString("method")
                  val response = when (method) {
                    "initialize" -> JSONObject().put("jsonrpc", "2.0").put("id", payload.opt("id"))
                        .put("result", JSONObject().put("protocolVersion", "2024-11-05")
                            .put("capabilities", JSONObject().put("tools", JSONObject()))
                            .put("serverInfo", JSONObject().put("name", "horacio-android").put("version", "0.1.0")))
                    "tools/list" -> photoVision.decorate(payload, horacioTools.decorate(payload, JSONObject().put("jsonrpc", "2.0")
                        .put("id", payload.opt("id")).put("result", JSONObject().put("tools", org.json.JSONArray()))))
                    else -> null
                  }
                  if (response != null) send("mcp", JSONObject().put("payload", response))
                }
            }
        }
    }
    private fun closeSession(keepConversation: Boolean = false) {
        memoryWriteAllowed = false
        memoryDeleteAllowed = false
        consoleMemoryReviewAllowed = false
        runCatching { continuity.finishReply() }
        if (!keepConversation) { automatic = false; pendingText = null; mode() }
        connectionEpoch.incrementAndGet()
        if (keepConversation) photoVision.resetCapability() else photoVision.clear()
        sleepAfterReply = false
        gate.close()
        runCatching { audio.close() }
        socket?.cancel(); socket = null
        state()
    }
    private fun updateMemoryIntent(text: String) {
        memoryWriteAllowed = HoracioMemoryRules.explicitlyRequestsRemember(text)
        memoryDeleteAllowed = HoracioMemoryRules.explicitlyRequestsForget(text)
        consoleMemoryReviewAllowed = HoracioMemoryRules.explicitlyRequestsConsoleMemoryReview(text)
    }
    private fun fail(message: String) {
        closeSession(); gate.fail(); state(); event(VoiceEvent("notice", message))
    }
    fun dispose() {
        if (disposed) return
        controls.execute { closeSession(); continuity.close(); disposed = true; http.dispatcher.executorService.shutdown(); http.connectionPool.evictAll(); controls.shutdownNow() }
    }
    companion object {
        fun isStandby(text: String): Boolean {
            var normalized = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{M}"), "").replace(Regex("[^a-z ]"), " ").replace(Regex(" +"), " ").trim()
            normalized = normalized.removePrefix("horacio ").removePrefix("horácio ").removePrefix("ok ").removeSuffix(" agora")
            return normalized in setOf("vai dormir", "pode dormir", "fique quieto", "fica quieto", "fique em standby", "fique em stand by", "pode desligar", "parar conversa")
        }
    }
}
