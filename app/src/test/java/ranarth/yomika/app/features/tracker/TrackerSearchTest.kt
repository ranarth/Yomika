package ranarth.yomika.app.features.tracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ranarth.yomika.app.features.tracker.data.TrackSearchResult
import ranarth.yomika.app.features.tracker.data.TrackerSearch

class TrackerSearchTest {

    @Test
    fun `bracketed alias is the first fallback`() {
        val fallbacks = TrackerSearch.titleFallbacks(
            "Reincarnation of the Suicidal Battle God (Doom Breaker)",
        )
        assertEquals("Doom Breaker", fallbacks.first())
        assertTrue(
            fallbacks.any {
                it.equals("reincarnation of the suicidal battle god", true)
            },
        )
        assertFalse(fallbacks.any { it.contains('(') })
    }

    @Test
    fun `trailing words drop progressively and stay capped`() {
        val fallbacks = TrackerSearch.titleFallbacks(
            "The Greatest Estate Developer: Second Season Returns Again",
        )
        assertTrue(fallbacks.size <= 8)
        assertTrue(fallbacks.all { it.length <= 64 })
        val lengths = fallbacks.map { it.split(' ').size }
        // Subtitle head first, then progressively shorter queries.
        assertTrue(fallbacks.any { it.equals("the greatest estate developer", true) })
        assertTrue(lengths.last() <= 3)
    }

    @Test
    fun `punctuation and accents normalize away`() {
        assertEquals(
            "l attaque des titans",
            TrackerSearch.normalize("L'Attaque des Titans!"),
        )
        assertEquals("pokemon", TrackerSearch.normalize("Pokémon"))
    }

    @Test
    fun `author metadata splits and unknown is skipped`() {
        assertEquals(
            listOf("Cheongdam"),
            TrackerSearch.authorQueries("Cheongdam"),
        )
        assertEquals(
            listOf("A One", "B Two"),
            TrackerSearch.authorQueries("A One, B Two (illustrator)"),
        )
        assertTrue(TrackerSearch.authorQueries("Unknown").isEmpty())
        assertTrue(TrackerSearch.authorQueries("").isEmpty())
    }

    private fun result(id: String, title: String, authors: String) =
        TrackSearchResult(
            id = id, title = title, pictureUrl = null, mediaType = "manhwa",
            publishingStatus = "currently_publishing", mean = null,
            synopsis = "", authors = authors, startDate = "",
            listStatus = null, listChapter = 0, listScore = 0.0,
            listStartDate = "", listFinishDate = "",
        )

    @Test
    fun `author candidates filter unrelated and rank title overlap`() {
        val results = listOf(
            result("1", "Other Work", "Someone Else"),
            result("2", "Doom Breaker Gaiden", "Cheongdam"),
            result("3", "Doom Breaker", "Cheongdam, Hae-Min"),
        )
        val candidates = TrackerSearch.authorCandidates(
            results, "Cheongdam", "Reincarnation of the Suicidal Battle God (Doom Breaker)",
        )
        assertEquals(listOf("2", "3"), candidates.map { it.id }.sorted())
        assertEquals(2, candidates.size)
    }

    @Test
    fun `rank by author moves credited results first`() {
        val results = listOf(
            result("1", "Same Title", "Someone Else"),
            result("2", "Same Title", "Cheongdam"),
        )
        assertEquals(
            listOf("2", "1"),
            TrackerSearch.rankByAuthor(results, "Cheongdam").map { it.id },
        )
        assertEquals(results, TrackerSearch.rankByAuthor(results, "Unknown"))
    }
}
