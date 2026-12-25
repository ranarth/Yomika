package ranarth.yomika.app.features.tracker

import org.junit.Assert.assertEquals
import org.junit.Test
import ranarth.yomika.app.features.tracker.data.TrackerScore

class TrackerScoreTest {

    @Test
    fun `parse accepts dot and comma, clamps and rounds to one decimal`() {
        assertEquals(8.5, TrackerScore.parse("8.5"), 0.0)
        assertEquals(8.5, TrackerScore.parse("8,5"), 0.0)
        assertEquals(8.0, TrackerScore.parse("8"), 0.0)
        assertEquals(0.0, TrackerScore.parse(""), 0.0)
        assertEquals(0.0, TrackerScore.parse("abc"), 0.0)
        assertEquals(10.0, TrackerScore.parse("11.5"), 0.0)
        assertEquals(8.6, TrackerScore.parse("8.55"), 0.0)
    }

    @Test
    fun `sanitize keeps partial decimal input valid`() {
        assertEquals("8.5", TrackerScore.sanitizeInput("8.5"))
        assertEquals("8.5", TrackerScore.sanitizeInput("8,5"))
        assertEquals("8.", TrackerScore.sanitizeInput("8."))
        assertEquals("8.5", TrackerScore.sanitizeInput("8.55"))
        assertEquals("0.5", TrackerScore.sanitizeInput(".5"))
        assertEquals("10", TrackerScore.sanitizeInput("11"))
        assertEquals("10", TrackerScore.sanitizeInput("10.5"))
        assertEquals("10.0", TrackerScore.sanitizeInput("10.0"))
        assertEquals("", TrackerScore.sanitizeInput(""))
        assertEquals("10", TrackerScore.sanitizeInput("8a5"))
    }

    @Test
    fun `format trims trailing zero`() {
        assertEquals("8.5", TrackerScore.format(8.5))
        assertEquals("8", TrackerScore.format(8.0))
        assertEquals("10", TrackerScore.format(10.0))
        assertEquals("0", TrackerScore.format(0.0))
    }

    @Test
    fun `mal int rounds to nearest`() {
        assertEquals(9, TrackerScore.malInt(8.5))
        assertEquals(8, TrackerScore.malInt(8.4))
        assertEquals(8, TrackerScore.malInt(8.0))
        assertEquals(0, TrackerScore.malInt(0.0))
        assertEquals(10, TrackerScore.malInt(10.0))
    }

    @Test
    fun `remote refresh keeps local decimal, different remote wins`() {
        // 8.5 was synced to MAL as 9; MAL reporting 9 must not erase 8.5.
        assertEquals(8.5, TrackerScore.mergeRemote(8.5, 9.0), 0.0)
        assertEquals(8.4, TrackerScore.mergeRemote(8.4, 8.0), 0.0)
        // Changed on MAL itself: remote wins.
        assertEquals(7.0, TrackerScore.mergeRemote(8.5, 7.0), 0.0)
        assertEquals(9.0, TrackerScore.mergeRemote(0.0, 9.0), 0.0)
    }
}
