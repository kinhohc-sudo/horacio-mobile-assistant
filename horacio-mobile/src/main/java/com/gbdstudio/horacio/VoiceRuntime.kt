package com.gbdstudio.horacio

import android.content.Context
import android.os.Handler
import android.os.Looper

/** One voice transport shared by Activity and foreground service, never two microphones. */
object VoiceRuntime {
    private var client: XiaoZhiVoiceClient? = null
    private val observers = linkedMapOf<Any, (VoiceEvent) -> Unit>()
    private val status = linkedMapOf<String, VoiceEvent>()
    private val main = Handler(Looper.getMainLooper())
    @Volatile var foreground = false
    @Synchronized fun get(context: Context): XiaoZhiVoiceClient {
        return client ?: XiaoZhiVoiceClient(context.applicationContext) { event ->
            main.post {
                if (event.type in setOf("mode", "state", "profile", "enrollment")) status[event.type] = event
                observers.values.toList().forEach { it(event) }
            }
        }.also { client = it }
    }
    fun observe(owner: Any, callback: (VoiceEvent) -> Unit) {
        observers[owner] = callback
        status.values.toList().forEach(callback)
    }
    fun remove(owner: Any) { observers.remove(owner) }
}
