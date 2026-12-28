package ranarth.yomika.app.features.settings.data

/**
 * One-tap presets for the Global translation advanced limits. The values are
 * (request timeout seconds, retry attempts, characters per request, parallel
 * requests); 0 characters is the existing Auto representation.
 */
enum class LimitTemplate(
    val timeoutSeconds: Int,
    val retryAttempts: Int,
    val maxCharsPerRequest: Int,
    val parallelRequests: Int,
) {
    Default(timeoutSeconds = 180, retryAttempts = 6, maxCharsPerRequest = 0, parallelRequests = 2),
    OpenRouter(timeoutSeconds = 500, retryAttempts = 4, maxCharsPerRequest = 1_000, parallelRequests = 2),
    Gemini(timeoutSeconds = 180, retryAttempts = 6, maxCharsPerRequest = 3_000, parallelRequests = 3),
    PaidApi(timeoutSeconds = 180, retryAttempts = 6, maxCharsPerRequest = 3_000, parallelRequests = 4),
    SlowerFreeApi(timeoutSeconds = 600, retryAttempts = 4, maxCharsPerRequest = 1_000, parallelRequests = 1),
    ;

    companion object {
        /** The preset the current limits exactly match, or null for Custom. */
        fun matching(
            timeoutSeconds: Int,
            retryAttempts: Int,
            maxCharsPerRequest: Int,
            parallelRequests: Int,
        ): LimitTemplate? = entries.firstOrNull { template ->
            template.timeoutSeconds == timeoutSeconds &&
                template.retryAttempts == retryAttempts &&
                template.maxCharsPerRequest == maxCharsPerRequest &&
                template.parallelRequests == parallelRequests
        }
    }
}
