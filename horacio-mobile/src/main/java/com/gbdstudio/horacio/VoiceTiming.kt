package com.gbdstudio.horacio

import android.content.Context
import android.os.SystemClock
import android.util.Log

/** Last foreground session's timing only; no audio, text, IDs or credentials. */
class VoiceTiming(context: Context) {
    private val prefs = context.getSharedPreferences("horacio_voice_timing", Context.MODE_PRIVATE)
    private val marked = mutableSetOf<String>()
    private var started = SystemClock.elapsedRealtime()
    @Synchronized fun reset() {
        started = SystemClock.elapsedRealtime(); marked.clear(); prefs.edit().clear().apply()
    }
    @Synchronized fun mark(stage: String) {
        if (!marked.add(stage)) return
        val ms = SystemClock.elapsedRealtime() - started
        prefs.edit().putLong(stage, ms).apply()
        Log.i("HoracioTiming", "$stage=$ms")
    }
}
