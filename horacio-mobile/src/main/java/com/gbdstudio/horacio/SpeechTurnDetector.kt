package com.gbdstudio.horacio

import kotlin.math.max
import kotlin.math.sqrt
import java.util.ArrayDeque

/** Local energy/pause detector, not speech recognition or speaker identification. */
class SpeechTurnDetector(private val pauseMs: Int = 1000) {
    data class Decision(val frames: List<ByteArray>, val started: Boolean = false, val ended: Boolean = false)
    private val preRoll = ArrayDeque<ByteArray>()
    private var noise = 60.0
    private var onset = 0
    private var quietMs = 0
    private var active = false
    private var done = false
    fun accept(pcm: ByteArray): Decision {
        require(pcm.size == 640) // 20ms, mono16, 16kHz
        if (done) return Decision(emptyList())
        val rms = rms(pcm)
        val voiced = rms > max(220.0, noise * 3.0)
        if (!voiced && !active) noise = (noise * .98 + rms * .02).coerceIn(20.0, 300.0)
        if (!active) {
            preRoll.addLast(pcm.copyOf())
            while (preRoll.size > 15) preRoll.removeFirst()
            onset = if (voiced) onset + 1 else max(0, onset - 1)
            if (onset < 6) return Decision(emptyList())
            active = true
            val frames = preRoll.toList(); preRoll.clear()
            return Decision(frames, started = true)
        }
        quietMs = if (voiced) 0 else quietMs + 20
        if (quietMs >= pauseMs) { done = true; return Decision(listOf(pcm), ended = true) }
        return Decision(listOf(pcm))
    }
    companion object {
        fun rms(pcm: ByteArray): Double {
            if (pcm.isEmpty()) return 0.0
            var total = 0.0
            for (i in pcm.indices step 2) {
                val sample = ((pcm[i].toInt() and 255) or (pcm[i + 1].toInt() shl 8)).toShort().toDouble()
                total += sample * sample
            }
            return sqrt(total / (pcm.size / 2))
        }
    }
}
