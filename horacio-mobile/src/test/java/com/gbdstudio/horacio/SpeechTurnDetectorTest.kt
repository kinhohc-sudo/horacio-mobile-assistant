package com.gbdstudio.horacio

import org.junit.Assert.*
import org.junit.Test

class SpeechTurnDetectorTest {
    private fun pcm(level: Int) = ByteArray(640).also { b -> for (i in b.indices step 2) { b[i] = level.toByte(); b[i+1] = (level shr 8).toByte() } }
    @Test fun silenceDoesNotUpload() { val d=SpeechTurnDetector(); repeat(1500) { val v=d.accept(pcm(0)); assertTrue(v.frames.isEmpty()); assertFalse(v.started); assertFalse(v.ended) } }
    @Test fun lowSteadyNoiseDoesNotStart() { val d=SpeechTurnDetector(); repeat(100) { assertFalse(d.accept(pcm(100)).started) } }
    @Test fun briefClickIsIgnored() { val d=SpeechTurnDetector(); assertFalse(d.accept(pcm(9000)).started); repeat(60) { assertTrue(d.accept(pcm(0)).frames.isEmpty()) } }
    @Test fun onsetIncludesPreRoll() { val d=SpeechTurnDetector(); repeat(10) { d.accept(pcm(0)) }; repeat(5) { assertFalse(d.accept(pcm(800)).started) }; val v=d.accept(pcm(800)); assertTrue(v.started); assertEquals(15,v.frames.size) }
    @Test fun naturalPauseKeepsTurn() { val d=SpeechTurnDetector(); repeat(6) { d.accept(pcm(800)) }; repeat(30) { assertFalse(d.accept(pcm(0)).ended) }; assertFalse(d.accept(pcm(800)).ended) }
    @Test fun endAfterOneSecondPauseOnlyOnce() { val d=SpeechTurnDetector(); repeat(6) { d.accept(pcm(800)) }; repeat(49) { assertFalse(d.accept(pcm(0)).ended) }; assertTrue(d.accept(pcm(0)).ended); repeat(20) { assertTrue(d.accept(pcm(800)).frames.isEmpty()) } }
    @Test fun negativeSamplesHaveSameEnergy() { assertEquals(SpeechTurnDetector.rms(pcm(800)),SpeechTurnDetector.rms(pcm(-800)),.001) }
}
