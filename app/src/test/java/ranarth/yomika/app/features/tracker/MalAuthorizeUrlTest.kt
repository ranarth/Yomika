package ranarth.yomika.app.features.tracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import ranarth.yomika.app.features.tracker.data.TrackerStore
import ranarth.yomika.app.features.tracker.data.malAuthorizeUrl

class MalAuthorizeUrlTest {

    @Test
    fun `authorize url matches Mihon shape exactly`() {
        val verifier = "A".repeat(64)
        assertEquals(
            "https://myanimelist.net/v1/oauth2/authorize" +
                "?client_id=client123" +
                "&code_challenge=$verifier" +
                "&response_type=code",
            malAuthorizeUrl("client123", verifier),
        )
    }

    @Test
    fun `random tokens stay in base64url alphabet`() {
        repeat(50) {
            val token = TrackerStore.randomToken(64)
            assertEquals(64, token.length)
            assertFalse(token.any { it == '.' || it == '~' || it == '%' || it == '+' })
        }
    }
}
