package com.gbdstudio.horacio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VisionEndpointPolicyTest {
    @Test fun acceptsOfficialHttpsVisionEndpoint() {
        val url = "https://api.xiaozhi.me/api/vision/explain"
        assertEquals(url, VisionEndpointPolicy.validate(url))
    }

    @Test fun upgradesOfficialHttpEndpoint() {
        assertEquals(
            "https://xiaozhi.me/vision/explain",
            VisionEndpointPolicy.validate("http://xiaozhi.me/vision/explain"),
        )
    }

    @Test fun rejectsForeignHostsAndUrlCredentials() {
        assertThrows(IllegalArgumentException::class.java) {
            VisionEndpointPolicy.validate("https://attacker.example/vision/explain")
        }
        assertThrows(IllegalArgumentException::class.java) {
            VisionEndpointPolicy.validate("https://user@api.xiaozhi.me/vision/explain")
        }
    }

    @Test fun rejectsExplicitPortsQueriesFragmentsAndEncodedPaths() {
        listOf(
            "https://api.xiaozhi.me:443/vision/explain",
            "https://api.xiaozhi.me/vision/explain?next=https://attacker.example",
            "https://api.xiaozhi.me/vision/explain#fragment",
            "https://api.xiaozhi.me/vision/%65xplain",
            "https://api.xiaozhi.me/other",
        ).forEach { url ->
            assertThrows("accepted unsafe URL: $url", IllegalArgumentException::class.java) {
                VisionEndpointPolicy.validate(url)
            }
        }
    }
}
