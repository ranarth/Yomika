package ranarth.yomika.translator

/** Lifecycle of one provider HTTP request (one chunk/group, incl. retries). */
enum class TranslationLogOutcome {
    RUNNING,
    SUCCESS,
    FAILED,
    TIMEOUT,
    CANCELLED,
    CACHE,
}

/**
 * One observation of a translation request, emitted while it runs and again
 * when it settles. [requestId] is stable across the attempts of one request
 * so a consumer can upsert a single log entry. Raw API keys never appear:
 * only the 1-based [keyIndex] within the configured key list and a masked
 * [keyLabel] such as `#2 ••••wxyz` (null for keyless providers).
 */
data class TranslationLogEvent(
    val requestId: String,
    val provider: ProviderId,
    val model: String? = null,
    val keyIndex: Int? = null,
    val keyLabel: String? = null,
    val host: String? = null,
    val units: Int = 0,
    val chars: Int = 0,
    val attempt: Int = 1,
    val httpStatus: Int? = null,
    /** Elapsed since the request started, at emission time. */
    val durationMs: Long? = null,
    /** Elapsed within the current attempt. */
    val attemptDurationMs: Long? = null,
    val outcome: TranslationLogOutcome = TranslationLogOutcome.RUNNING,
    val error: String? = null,
    /**
     * True when the request has settled. A failed attempt that will be
     * retried is not final: the request is still running.
     */
    val isFinal: Boolean = false,
)

/**
 * Optional sink for [TranslationLogEvent]s. Null (the default) disables
 * logging entirely; providers must never fail a translation because a
 * listener threw.
 */
fun interface TranslationEventListener {
    fun onEvent(event: TranslationLogEvent)
}

/** Masked key label for logs: `#2 ••••wxyz`. Never returns the raw key. */
fun maskedKeyLabel(index: Int, key: String?): String? {
    val trimmed = key?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val tail = if (trimmed.length <= 4) "••••" else "••••" + trimmed.takeLast(4)
    return "#${index + 1} $tail"
}
