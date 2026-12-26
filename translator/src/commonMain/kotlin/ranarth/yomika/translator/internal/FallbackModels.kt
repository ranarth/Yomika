package ranarth.yomika.translator.internal

import ranarth.yomika.translator.TranslationError
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Maximum fallback models kept after the primary (Stitch design: 5). */
internal const val MAX_FALLBACK_MODELS = 5

/**
 * The model chain for one request, MiruProxy-style: primary first, then the
 * fallbacks in the order the user added them. Blanks, duplicates and the
 * primary itself are dropped; at most [MAX_FALLBACK_MODELS] fallbacks stay.
 */
internal fun modelChain(primary: String, fallbacks: List<String>): List<String> =
    listOf(primary) + fallbacks.map { it.trim() }
        .filter { it.isNotEmpty() && it != primary }
        .distinct()
        .take(MAX_FALLBACK_MODELS)

/**
 * Recently failed models move to the back of the queue (MiruProxy cooldown
 * ordering); the relative order inside each half is preserved.
 */
internal fun orderByCooldown(
    chain: List<String>,
    cooling: Set<String>,
): List<String> = chain.sortedBy { if (it in cooling) 1 else 0 }

/**
 * Whether a failure may move on to the next model. Preflight/permission
 * failures are about the endpoint, not the model, so they stay terminal;
 * everything else (rate limit, server, bad output, model not found, auth,
 * quota) gets its chance on the next model, like MiruProxy.
 */
internal fun shouldFallback(error: TranslationError): Boolean = when (error) {
    is TranslationError.LocalNetworkRequired,
    is TranslationError.CleartextNotAllowed,
    TranslationError.Cancelled,
    -> false
    else -> true
}

/** Cooldown after a model failure: 25s when rate limited, 3s otherwise. */
internal fun fallbackCooldown(error: TranslationError): Duration =
    if (error is TranslationError.RateLimited) 25.seconds else 3.seconds
