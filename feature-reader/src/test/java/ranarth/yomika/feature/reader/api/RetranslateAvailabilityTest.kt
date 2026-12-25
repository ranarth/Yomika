package ranarth.yomika.feature.reader.api

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetranslateAvailabilityTest {

    @Test
    fun `enabled only with a pair, a loaded chapter and no running translation`() {
        assertTrue(
            retranslateAvailability(
                hasPair = true,
                chapterReady = true,
                translationLoading = false,
            ),
        )
        assertFalse(
            retranslateAvailability(
                hasPair = false,
                chapterReady = true,
                translationLoading = false,
            ),
        )
        assertFalse(
            retranslateAvailability(
                hasPair = true,
                chapterReady = false,
                translationLoading = false,
            ),
        )
        assertFalse(
            retranslateAvailability(
                hasPair = true,
                chapterReady = true,
                translationLoading = true,
            ),
        )
    }

    @Test
    fun `again wording only after an attempt or a visible translation`() {
        // Never translated, never attempted: first attempt, not a retry.
        assertFalse(chapterTranslationIsRetry(attempted = false, hasVisibleTranslation = false))
        assertTrue(chapterTranslationIsRetry(attempted = true, hasVisibleTranslation = false))
        assertTrue(chapterTranslationIsRetry(attempted = false, hasVisibleTranslation = true))
    }
}
