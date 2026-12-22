package com.gbdstudio.horacio

import org.junit.Assert.*
import org.junit.Test

class VoiceGateTest {
    private fun connected() = VoiceGate().apply { connecting(); hello("session-a") }
    @Test fun noAutoMicrophone() { val g = connected(); assertEquals(VoiceGate.Phase.IDLE, g.phase); assertFalse(g.requested) }
    @Test fun captureOnlyInCurrentTurn() { val g = connected(); val old = g.listen(); g.abort(); g.listen(); assertFalse(g.acceptsCapture(old)) }
    @Test fun rejectedWrongSession() { val g = connected(); g.listen(); assertFalse(g.startTts("session-b")) }
    @Test fun noAudioBeforeRequest() { val g = connected(); assertFalse(g.startTts("session-a")); assertFalse(g.acceptsPacket()) }
    @Test fun abortDropsLateResponse() { val g = connected(); g.listen(); g.startTts("session-a"); g.abort(); assertFalse(g.startTts("session-a")); assertFalse(g.acceptsPacket()) }
    @Test fun playbackEndsOnlyOnLocalEvent() { val g = connected(); g.listen(); g.inputDone(); g.startTts("session-a"); assertEquals(VoiceGate.Phase.SPEAKING, g.phase); g.played(g.generation); assertEquals(VoiceGate.Phase.IDLE, g.phase) }
    @Test fun stalePlaybackCannotEndNextTurn() { val g = connected(); g.listen(); val old = g.generation; g.abort(); g.listen(); g.startTts("session-a"); g.played(old); assertEquals(VoiceGate.Phase.SPEAKING, g.phase) }
    @Test fun sleepClosesSession() { val g = connected(); g.listen(); g.close(); assertNull(g.session); assertFalse(g.acceptsPacket()); assertEquals(VoiceGate.Phase.DISCONNECTED, g.phase) }
    @Test fun fiveConversations() { val g = connected(); repeat(5) { g.listen(); g.inputDone(); assertTrue(g.startTts("session-a")); g.played(g.generation); assertEquals(VoiceGate.Phase.IDLE, g.phase) } }
    @Test fun disconnectedCannotCapture() { val g = VoiceGate(); assertThrows(IllegalStateException::class.java) { g.listen() } }
    @Test fun failureClosesGates() { val g = connected(); val epoch = g.listen(); g.fail(); assertFalse(g.acceptsCapture(epoch)); assertFalse(g.startTts("session-a")) }
    @Test fun completedResponseCannotRestartWithoutRequest() { val g = connected(); g.listen(); g.startTts("session-a"); g.played(g.generation); assertFalse(g.startTts("session-a")) }
}
