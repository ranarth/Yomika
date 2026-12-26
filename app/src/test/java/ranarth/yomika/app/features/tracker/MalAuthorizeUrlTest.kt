package ranarth.yomika.app.features.tracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ranarth.yomika.app.features.tracker.data.TrackerStore

class MalAuthorizeUrlTest {

    @Test
    fun `random tokens use original pkce alphabet`() {
        val alphabet =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        repeat(50) {
            val token = TrackerStore.randomToken(64)
            assertEquals(64, token.length)
            assertTrue(token.all { it in alphabet })
        }
    }
}
