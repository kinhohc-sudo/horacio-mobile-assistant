package com.gbdstudio.horacio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** In-memory conversation context scoped to the Horácio app process. No Lilo/Guardian upload. */
class ConversationContinuity(@Suppress("UNUSED_PARAMETER") context: Context) {
    private val turns = JSONArray()
    private var assistantReply = ""
    @Synchronized fun begin() { assistantReply = "" }
    @Synchronized fun record(role: String, text: String) {
        if (role !in setOf("user", "assistant") || text.isBlank()) return
        turns.put(JSONObject().put("role", role).put("text", text.trim().take(2000)))
        while (turns.length() > 16) turns.remove(0)
    }
    @Synchronized fun finishReply() {
        if (assistantReply.isNotBlank()) { record("assistant", assistantReply); assistantReply = "" }
    }
    @Synchronized fun snapshot(): JSONObject = JSONObject().put("scope", "horacio-local-process")
        .put("shared_with_guardian", false).put("shared_with_lilo", false).put("turns", JSONArray(turns.toString()))
    fun reply(@Suppress("UNUSED_PARAMETER") request: JSONObject): JSONObject? = null
    fun decorate(@Suppress("UNUSED_PARAMETER") request: JSONObject, response: JSONObject): JSONObject = response
    fun close() { synchronized(this) { assistantReply = ""; while (turns.length() > 0) turns.remove(0) } }
}
