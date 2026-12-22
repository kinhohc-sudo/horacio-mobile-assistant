package com.gbdstudio.horacio

/** Keeps the idle typing loop in sync with authoritative voice-session events. */
internal fun avatarAwakeAfterVoiceEvent(
    current: Boolean,
    type: String,
    value: String
): Boolean = when {
    type == "mode" -> value == "on"
    type == "state" && value == "SPEAKING" -> true
    type == "state" && value in setOf("ERROR", "DISCONNECTED") -> false
    else -> current
}
