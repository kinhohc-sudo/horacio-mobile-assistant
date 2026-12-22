package com.gbdstudio.horacio

/** Pure session gate. The server's TTS stop is distinct from the local playback end. */
class VoiceGate {
    enum class Phase { DISCONNECTED, CONNECTING, IDLE, LISTENING, THINKING, SPEAKING, ERROR }
    var phase = Phase.DISCONNECTED; private set
    var session: String? = null; private set
    var generation = 0L; private set
    var requested = false; private set
    @Synchronized fun connecting() { generation++; phase = Phase.CONNECTING; requested = false }
    @Synchronized fun hello(id: String) { require(id.isNotBlank()); session = id; phase = Phase.IDLE }
    @Synchronized fun listen(): Long {
        check(phase == Phase.IDLE)
        generation++; requested = true; phase = Phase.LISTENING
        return generation
    }
    @Synchronized fun inputDone() { if (phase == Phase.LISTENING) phase = Phase.THINKING }
    @Synchronized fun startTts(id: String?): Boolean {
        if (!requested || (id != null && id != session)) return false
        phase = Phase.SPEAKING; return true
    }
    @Synchronized fun acceptsPacket() = requested && phase == Phase.SPEAKING
    @Synchronized fun acceptsCapture(epoch: Long) = epoch == generation && phase == Phase.LISTENING
    @Synchronized fun played(epoch: Long) { if (generation == epoch && phase == Phase.SPEAKING) { phase = Phase.IDLE; requested = false } }
    @Synchronized fun abort() { generation++; requested = false; phase = if (session != null) Phase.IDLE else Phase.DISCONNECTED }
    @Synchronized fun close() { generation++; requested = false; session = null; phase = Phase.DISCONNECTED }
    @Synchronized fun fail() { generation++; requested = false; phase = Phase.ERROR }
}
