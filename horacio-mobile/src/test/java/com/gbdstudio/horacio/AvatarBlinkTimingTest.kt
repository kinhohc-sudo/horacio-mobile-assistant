package com.gbdstudio.horacio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarBlinkTimingTest {
    @Test fun blinkIntervalsStayNaturalAndRepeatDeterministically() {
        val cadence = (0..4).map(AvatarBlinkTiming::intervalAfter)
        assertTrue(cadence.all { it in 3000L..5000L })
        assertEquals(cadence, (5..9).map(AvatarBlinkTiming::intervalAfter))
    }

    @Test fun eyesCloseOnlyBriefly() {
        assertTrue(AvatarBlinkTiming.CLOSED_DURATION_MS in 80L..180L)
    }
}
