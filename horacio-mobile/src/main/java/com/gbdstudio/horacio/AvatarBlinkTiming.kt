package com.gbdstudio.horacio

/** Fixed, low-frequency blink cadence for repeatable preview behavior. */
internal object AvatarBlinkTiming {
    private val intervalsMs = intArrayOf(3600, 4300, 3200, 4700, 3900)
    const val CLOSED_DURATION_MS = 125L

    fun intervalAfter(blinkIndex: Int): Long = intervalsMs[blinkIndex % intervalsMs.size].toLong()
}
