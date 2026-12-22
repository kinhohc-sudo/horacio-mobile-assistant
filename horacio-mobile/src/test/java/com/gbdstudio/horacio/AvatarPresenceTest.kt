package com.gbdstudio.horacio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarPresenceTest {
    @Test fun speakingWakesAvatarEvenIfModeEventWasMissed() {
        assertTrue(avatarAwakeAfterVoiceEvent(false, "state", "SPEAKING"))
    }

    @Test fun idleKeepsAvatarAwakeAfterSpeechStarts() {
        assertTrue(avatarAwakeAfterVoiceEvent(true, "state", "IDLE"))
    }

    @Test fun disconnectAndErrorReturnToIdlePresentation() {
        assertFalse(avatarAwakeAfterVoiceEvent(true, "state", "DISCONNECTED"))
        assertFalse(avatarAwakeAfterVoiceEvent(true, "state", "ERROR"))
    }

    @Test fun modeEventStillControlsIdlePresence() {
        assertTrue(avatarAwakeAfterVoiceEvent(false, "mode", "on"))
        assertFalse(avatarAwakeAfterVoiceEvent(true, "mode", "off"))
    }
}
