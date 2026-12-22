package com.gbdstudio.horacio

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Per-installation identity. No Windows/ESP32/Box token is imported. */
class XiaoZhiIdentity(context: Context) {
    private val file = File(context.filesDir, "xiaozhi-voice.enc")
    private val alias = "horacio-voice-installation-v1"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    @Synchronized fun load(): JSONObject {
        if (file.exists()) {
            val blob = JSONObject(file.readText())
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(blob.getString("iv"), Base64.NO_WRAP)))
            return JSONObject(String(cipher.doFinal(Base64.decode(blob.getString("data"), Base64.NO_WRAP)), Charsets.UTF_8))
        }
        val random = ByteArray(6).also { SecureRandom().nextBytes(it); it[0] = 2 }
        return JSONObject().put("device_id", random.joinToString(":") { "%02x".format(it.toInt() and 255) })
            .put("client_id", UUID.randomUUID().toString()).put("activated", false).put("profile_confirmed", false)
            .also { save(it) }
    }
    @Synchronized fun save(config: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.doFinal(config.toString().toByteArray(Charsets.UTF_8))
        val temp = File(file.parentFile, file.name + ".pending")
        temp.writeText(JSONObject().put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(data, Base64.NO_WRAP)).toString())
        check(temp.renameTo(file)) { "IDENTITY_SAVE_FAILED" }
    }
}
