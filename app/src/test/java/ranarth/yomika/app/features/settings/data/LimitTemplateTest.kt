package ranarth.yomika.app.features.settings.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LimitTemplateTest {

    @Test
    fun presetsMapToTimeoutRetryCharsAndParallel() {
        assertPreset(LimitTemplate.Default, 180, 6, 0, 2)
        assertPreset(LimitTemplate.OpenRouter, 500, 4, 1_000, 2)
        assertPreset(LimitTemplate.Gemini, 180, 6, 3_000, 3)
        assertPreset(LimitTemplate.PaidApi, 180, 6, 3_000, 4)
        assertPreset(LimitTemplate.SlowerFreeApi, 600, 4, 1_000, 1)
    }

    @Test
    fun matchingFindsExactPresetAndRejectsCustomValues() {
        assertEquals(
            LimitTemplate.Default,
            LimitTemplate.matching(
                timeoutSeconds = 180,
                retryAttempts = 6,
                maxCharsPerRequest = 0,
                parallelRequests = 2,
            ),
        )
        assertEquals(
            LimitTemplate.OpenRouter,
            LimitTemplate.matching(
                timeoutSeconds = 500,
                retryAttempts = 4,
                maxCharsPerRequest = 1_000,
                parallelRequests = 2,
            ),
        )
        // One slider moved off a preset is Custom, not the nearest preset.
        assertNull(
            LimitTemplate.matching(
                timeoutSeconds = 180,
                retryAttempts = 6,
                maxCharsPerRequest = 0,
                parallelRequests = 8,
            ),
        )
    }

    private fun assertPreset(
        template: LimitTemplate,
        timeoutSeconds: Int,
        retryAttempts: Int,
        maxCharsPerRequest: Int,
        parallelRequests: Int,
    ) {
        assertEquals(timeoutSeconds, template.timeoutSeconds)
        assertEquals(retryAttempts, template.retryAttempts)
        assertEquals(maxCharsPerRequest, template.maxCharsPerRequest)
        assertEquals(parallelRequests, template.parallelRequests)
    }
}
