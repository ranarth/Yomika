package ranarth.yomika.translator.internal

import ranarth.yomika.translator.ProviderId
import ranarth.yomika.translator.TranslationError
import ranarth.yomika.translator.TranslationFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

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

/**
 * Runs one request group through the model chain shared by every LLM
 * provider: primary first, then each fallback in order until one succeeds.
 * A model that just failed cools down to the back of the queue for the next
 * groups (MiruProxy-style) instead of being retried first every time.
 * Preflight/endpoint failures stay terminal; the last failure is rethrown
 * when every model fails. Returns the result and the model that produced it.
 */
internal class FallbackModelChain(
    private val provider: ProviderId,
    private val fallbackModels: List<String>,
    private val timeSource: TimeSource,
) {
    private val cooldownMutex = Mutex()
    private val coolingUntil = mutableMapOf<String, TimeMark>()

    suspend fun <T> run(primary: String, block: suspend (String) -> T): Pair<T, String> {
        val chain = orderedChain(primary)
        var lastFailure: TranslationFailure? = null
        for ((index, model) in chain.withIndex()) {
            try {
                return block(model) to model
            } catch (e: CancellationException) {
                throw e
            } catch (e: TranslationFailure) {
                if (e.preflight || !shouldFallback(e.error) || index == chain.lastIndex) {
                    throw e
                }
                coolDown(model, e.error)
                lastFailure = e
            }
        }
        throw lastFailure ?: TranslationFailure(
            TranslationError.InvalidRequest(provider, "model is required"),
        )
    }

    private suspend fun orderedChain(primary: String): List<String> {
        val chain = modelChain(primary, fallbackModels)
        if (chain.size == 1) return chain
        val cooling = cooldownMutex.withLock {
            coolingUntil.entries.removeAll { it.value.hasPassedNow() }
            coolingUntil.keys.toSet()
        }
        return orderByCooldown(chain, cooling)
    }

    private suspend fun coolDown(model: String, error: TranslationError) {
        cooldownMutex.withLock {
            coolingUntil[model] = timeSource.markNow() + fallbackCooldown(error)
        }
    }
}

/** Every model that contributed, primary first, for ProviderResult naming. */
internal fun usedModelLabel(primary: String, used: List<String>): String =
    used.distinct().sortedBy { if (it == primary) 0 else 1 }.joinToString(", ")
