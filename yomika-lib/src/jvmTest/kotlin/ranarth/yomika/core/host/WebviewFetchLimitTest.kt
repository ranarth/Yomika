package ranarth.yomika.core.host

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Per-source hidden-WebView ceiling: one fetch in flight, twelve per minute.
class WebviewFetchLimitTest {

    @Test
    fun twelveLaunchesPerWindowAreAllowed() {
        val starts = (0L until 12L).map { it * 1_000L }
        assertTrue(WebviewFetchLimit.allows(0, starts.take(11), 11_000L))
        assertFalse(WebviewFetchLimit.allows(0, starts, 11_000L))
    }

    @Test
    fun windowSlides() {
        val starts = (0L until 12L).map { it * 1_000L }
        assertFalse(WebviewFetchLimit.allows(0, starts, 59_999L))
        assertTrue(WebviewFetchLimit.allows(0, starts, 60_000L))
    }

    @Test
    fun staleStartsDoNotCount() {
        val old = (0L until 12L).toList()
        assertTrue(WebviewFetchLimit.allows(0, old, 120_000L))
    }

    @Test
    fun oneConcurrentFetchOnly() {
        assertTrue(WebviewFetchLimit.allows(0, emptyList(), 0L))
        assertFalse(WebviewFetchLimit.allows(1, emptyList(), 0L))
    }
}
