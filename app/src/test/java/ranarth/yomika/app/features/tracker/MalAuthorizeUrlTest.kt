package ranarth.yomika.app.features.tracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ranarth.yomika.app.features.tracker.data.TrackerStore

class MalAuthorizeUrlTest {

    @Test
    fun `code verifier matches Mihon pkce shape`() {
        // Mihon PkceUtil: 50 random bytes, base64url without padding.
        val alphabet =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        repeat(50) {
            val verifier = TrackerStore.generateCodeVerifier()
            assertEquals(67, verifier.length)
            assertTrue(verifier.all { it in alphabet })
        }
    }
}
