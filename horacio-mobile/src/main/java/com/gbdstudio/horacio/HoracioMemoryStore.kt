package com.gbdstudio.horacio

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Explicit, encrypted, app-private facts. Chat transcripts are never written here automatically. */
class HoracioMemoryStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "horacio-memory.enc")
    private val alias = "horacio-private-memory-v1"

    @Synchronized fun remember(raw: String): JSONObject {
        val fact = HoracioMemoryRules.validateFact(raw)
        val all = read()
        val id = UUID.randomUUID().toString().take(8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = cipher.doFinal(fact.toByteArray(Charsets.UTF_8))
        all.put(JSONObject().put("id", id).put("at", System.currentTimeMillis())
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(data, Base64.NO_WRAP)))
        while (all.length() > MAX_FACTS) all.remove(0)
        write(all)
        return JSONObject().put("id", id).put("saved", true)
    }

    /** Save a reviewed console-context fact locally, skipping exact duplicates without deleting the source. */
    @Synchronized fun rememberReviewed(raw: String): JSONObject {
        val fact = HoracioMemoryRules.validateFact(raw)
        val all = read()
        for (i in 0 until all.length()) {
            val row = all.getJSONObject(i)
            if (decrypt(row).equals(fact, ignoreCase = true))
                return JSONObject().put("id", row.getString("id")).put("saved", false)
        }
        val id = UUID.randomUUID().toString().take(8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = cipher.doFinal(fact.toByteArray(Charsets.UTF_8))
        all.put(JSONObject().put("id", id).put("at", System.currentTimeMillis())
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(data, Base64.NO_WRAP)))
        while (all.length() > MAX_FACTS) all.remove(0)
        write(all)
        return JSONObject().put("id", id).put("saved", true)
    }

    /** Replace the previous automatically curated fact in the same topic; explicit user notes are untouched. */
    @Synchronized fun rememberAutomatically(topic: String, raw: String): JSONObject {
        require(topic.matches(Regex("[a-z0-9.]{3,60}"))) { "MEMORY_TOPIC_INVALID" }
        val fact = HoracioMemoryRules.validateFact(raw)
        val all = read()
        val topicHash = MessageDigest.getInstance("SHA-256").digest(topic.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        var existingId = ""
        var changed = true
        for (i in all.length() - 1 downTo 0) {
            val row = all.getJSONObject(i)
            if (row.optString("automatic_topic") == topicHash) {
                existingId = row.optString("id")
                if (decrypt(row) == fact) changed = false
                all.remove(i)
            }
        }
        if (!changed) return JSONObject().put("id", existingId).put("saved", false)
        val id = UUID.randomUUID().toString().take(8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = cipher.doFinal(fact.toByteArray(Charsets.UTF_8))
        all.put(JSONObject().put("id", id).put("at", System.currentTimeMillis()).put("automatic_topic", topicHash)
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP)).put("data", Base64.encodeToString(data, Base64.NO_WRAP)))
        while (all.length() > MAX_FACTS) all.remove(0)
        write(all)
        return JSONObject().put("id", id).put("saved", true)
    }

    @Synchronized fun recall(query: String): JSONArray {
        val clean = query.trim().take(200)
        require(clean.length >= 2) { "MEMORY_QUERY_TOO_SHORT" }
        val matches = mutableListOf<Triple<Int, Long, JSONObject>>()
        val all = read()
        for (i in 0 until all.length()) {
            val row = all.getJSONObject(i)
            val fact = decrypt(row)
            val score = HoracioMemoryRules.score(clean, fact)
            if (score >= (HoracioMemoryRules.queryTokenCount(clean) + 1) / 2) matches += Triple(score, row.optLong("at"), JSONObject()
                .put("id", row.getString("id")).put("text", fact))
        }
        return JSONArray().also { out -> matches.sortedWith(compareByDescending<Triple<Int, Long, JSONObject>> { it.first }.thenByDescending { it.second })
            .take(5).forEach { out.put(it.third) } }
    }

    /** Resolve semantic Vectorize IDs against the local encrypted facts; cloud never stores fact text. */
    @Synchronized fun recallByIds(ids: JSONArray): JSONArray {
        val all = read()
        val byId = HashMap<String, JSONObject>()
        for (i in 0 until all.length()) {
            val row = all.getJSONObject(i)
            byId[row.optString("id")] = row
        }
        return JSONArray().also { out ->
            for (i in 0 until ids.length()) {
                val id = ids.optString(i)
                val row = byId[id] ?: continue
                out.put(JSONObject().put("id", id).put("text", decrypt(row)))
            }
        }
    }

    @Synchronized fun listRecent(): JSONArray {
        val all = read()
        return JSONArray().also { out ->
            for (i in maxOf(0, all.length() - 20) until all.length()) {
                val row = all.getJSONObject(i)
                out.put(JSONObject().put("id", row.getString("id")).put("text", decrypt(row)))
            }
        }
    }

    @Synchronized fun forget(id: String): Boolean {
        require(id.matches(Regex("[a-f0-9-]{8,36}"))) { "MEMORY_ID_INVALID" }
        val all = read(); val kept = JSONArray(); var removed = false
        for (i in 0 until all.length()) {
            val row = all.getJSONObject(i)
            if (row.optString("id") == id) removed = true else kept.put(row)
        }
        if (removed) write(kept)
        return removed
    }

    private fun decrypt(row: JSONObject): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(row.getString("iv"), Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(row.getString("data"), Base64.NO_WRAP)), Charsets.UTF_8)
    }

    private fun read(): JSONArray {
        if (!file.exists()) return JSONArray()
        val root = JSONObject(file.readText())
        require(root.optInt("version") == 1) { "MEMORY_VERSION_UNSUPPORTED" }
        return root.optJSONArray("facts") ?: JSONArray()
    }

    private fun write(facts: JSONArray) {
        val tmp = File(file.parentFile, file.name + ".pending")
        tmp.writeText(JSONObject().put("version", 1).put("facts", facts).toString())
        if (!tmp.renameTo(file)) { tmp.delete(); error("MEMORY_SAVE_FAILED") }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    companion object { private const val MAX_FACTS = 200 }
}
