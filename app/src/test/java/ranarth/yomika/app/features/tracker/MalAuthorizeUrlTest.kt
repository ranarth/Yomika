package ranarth.yomika.app.features.tracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import ranarth.yomika.app.features.tracker.data.TrackerStore
import ranarth.yomika.app.features.tracker.data.malAuthorizeUrl

class MalAuthorizeUrlTest {

    @Test
    fun `authorize url matches MAL docs shape exactly`() {
        val verifier = "A".repeat(64)
        assertEquals(
            "https://myanimelist.net/v1/oauth2/authorize" +
                "?response_type=code" +
                "&client_id=client123" +
                "&state=state123" +
                "&redirect_uri=yomika%3A%2F%2Fmyanimelist-auth" +
                "&code_challenge=$verifier" +
                "&code_challenge_method=plain",
            malAuthorizeUrl("client123", verifier, "state123"),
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
