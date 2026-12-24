package ranarth.yomika.translator.internal

import ranarth.yomika.translator.ProviderId
import ranarth.yomika.translator.TranslationError
import ranarth.yomika.translator.TranslationEventListener
import ranarth.yomika.translator.TranslationFailure
import ranarth.yomika.translator.TranslationLogEvent
import ranarth.yomika.translator.TranslationLogOutcome
import ranarth.yomika.translator.maskedKeyLabel
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Per-request facts a provider hands the executor for translation logs. */
internal data class TranslationLogContext(
    val units: Int = 0,
    val chars: Int = 0,
)

internal class KeyedHttpExecutor(
    private val keys: KeyRotator,
    private val provider: ProviderId,
    private val maxAttempts: Int,
    private val keyCooldown: Boolean = true,
    /** Maps endpoint-specific failure statuses to terminal typed errors. */
    private val mapFailure: ((status: Int, body: String) -> TranslationError?)? = null,
    /** Optional translation-log sink; null disables request logging. */
    private val eventListener: TranslationEventListener? = null,
    private val logModel: String? = null,
    private val logHost: String? = null,
    /** Keyless endpoint: the synthetic key must not appear in logs. */
    private val keyless: Boolean = false,
    /** Built-in fallback key that must not appear in logs as the user's. */
    private val syntheticKey: String? = null,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    suspend fun <T> execute(
        request: suspend (key: String?) -> HttpResponse,
        parse: suspend (HttpResponse) -> T,
        /**
         * A line-count mismatch is deterministic for HTML providers: the same
         * body yields the same count. Those callers recover by bisecting the
         * chunk, so retrying here would multiply requests (maxAttempts per
         * bisection node) before the fallback even starts.
         */
        retryTruncated: Boolean = true,
        logContext: TranslationLogContext? = null,
    ): T {
        val log = RequestLog(logContext)
        var lastError: TranslationError? = null
        var attempt = 0

        while (attempt < maxAttempts.coerceAtLeast(1)) {
            val rotated = keys.nextKey()
            if (rotated == null) {
                lastError = lastError ?: TranslationError.Auth(provider, "no usable API key")
                log.failed(attempt + 1, null, null, lastError, final = true)
                break
            }
            val key = rotated.key
            log.running(attempt + 1, rotated)

            val response = try {
                request(key)
            } catch (e: CancellationException) {
                log.cancelled(attempt + 1, rotated)
                throw e
            } catch (e: TranslationFailure) {
                // A transport preflight already named the cause; retrying it
                // would turn an actionable error into a generic network one.
                if (e.preflight) {
                    log.failed(attempt + 1, rotated, null, e.error, final = true)
                    throw e
                }
                // Provider timeouts surface as typed failures too; keep the
                // existing network backoff/retry for them.
                lastError = e.error
                log.failed(
                    attempt + 1, rotated, null, e.error,
                    final = attempt + 1 >= maxAttempts.coerceAtLeast(1),
                )
                attempt++
                if (attempt < maxAttempts) delay(backoff(attempt))
                continue
            } catch (e: Throwable) {
                // Network errors are not key-specific; back off and retry with the same key.
                lastError = TranslationError.Network(provider, stripQuery(e.message))
                log.failed(
                    attempt + 1, rotated, null, lastError,
                    final = attempt + 1 >= maxAttempts.coerceAtLeast(1),
                )
                attempt++
                if (attempt < maxAttempts) delay(backoff(attempt))
                continue
            }

            if (response.status.isSuccess()) {
                keys.reset(key)
                try {
                    val parsed = parse(response)
                    log.success(attempt + 1, rotated, response.status.value)
                    return parsed
                } catch (e: CancellationException) {
                    log.cancelled(attempt + 1, rotated)
                    throw e
                } catch (e: TranslationFailure) {
                    if (!retryTruncated || e.error !is TranslationError.Truncated) {
                        log.failed(attempt + 1, rotated, response.status.value, e.error, final = true)
                        throw e
                    }
                    lastError = e.error
                    log.failed(
                        attempt + 1, rotated, response.status.value, e.error,
                        final = attempt + 1 >= maxAttempts.coerceAtLeast(1),
                    )
                } catch (e: Throwable) {
                    val error = TranslationError.InvalidResponse(
                        provider,
                        e.message ?: "parse failed",
                    )
                    log.failed(attempt + 1, rotated, response.status.value, error, final = true)
                    throw TranslationFailure(error)
                }

                attempt++
                if (attempt < maxAttempts) delay(backoff(attempt))
                continue
            }

            val rawBody = response.bodyAsText().take(2_000)
            val body = failureDetail(rawBody)
            val status = response.status.value
            mapFailure?.invoke(status, rawBody)?.let { error ->
                log.failed(attempt + 1, rotated, status, error, final = true)
                throw TranslationFailure(error)
            }
            var retryImmediately = false
            when (status) {
                400 -> {
                    if (isInvalidKey(rawBody)) {
                        if (keyCooldown) keys.coolDown(key, AUTH_COOLDOWN)
                        lastError = TranslationError.Auth(provider, body)
                    } else {
                        val error = TranslationError.InvalidRequest(
                            provider,
                            "HTTP 400: $body",
                        )
                        log.failed(attempt + 1, rotated, status, error, final = true)
                        throw TranslationFailure(error)
                    }
                }

                401, 403 -> {
                    if (isQuotaBody(rawBody)) {
                        val error = TranslationError.Quota(provider, body)
                        log.failed(attempt + 1, rotated, status, error, final = true)
                        throw TranslationFailure(error)
                    }
                    if (keyCooldown) keys.coolDown(key, AUTH_COOLDOWN)
                    lastError = TranslationError.Auth(provider, body)
                }

                429 -> {
                    if (isQuotaBody(rawBody)) {
                        val error = TranslationError.Quota(provider, body)
                        log.failed(attempt + 1, rotated, status, error, final = true)
                        throw TranslationFailure(error)
                    }
                    val retryAfter = response.headers[HttpHeaders.RetryAfter]
                        ?.toLongOrNull()
                        ?.seconds
                    lastError = TranslationError.RateLimited(provider, retryAfter, body)
                    if (keyCooldown) {
                        // Rotate to a healthy key immediately; only wait when this is the
                        // last usable key. Never keep it cooling longer than the capped wait.
                        val hasAnotherKey = keys.availableCount() > 1
                        if (retryAfter != null) {
                            keys.coolDown(
                                key,
                                if (hasAnotherKey) retryAfter else retryAfter.coerceAtMost(MAX_RETRY_DELAY),
                            )
                            retryImmediately = hasAnotherKey
                        } else if (hasAnotherKey) {
                            keys.coolDown(key, backoff(attempt + 1))
                            retryImmediately = true
                        }
                    }
                }

                in 500..599 -> {
                    lastError = TranslationError.Server(provider, status, body)
                }

                // DeepL signals an exhausted character quota with 456.
                456 -> {
                    val error = TranslationError.Quota(provider, body)
                    log.failed(attempt + 1, rotated, status, error, final = true)
                    throw TranslationFailure(error)
                }

                else -> {
                    val error = TranslationError.InvalidRequest(
                        provider,
                        "HTTP $status: $body",
                    )
                    log.failed(attempt + 1, rotated, status, error, final = true)
                    throw TranslationFailure(error)
                }
            }

            log.failed(
                attempt + 1, rotated, status, lastError,
                final = attempt + 1 >= maxAttempts.coerceAtLeast(1),
            )
            attempt++
            if (attempt >= maxAttempts) break
            if (retryImmediately) continue
            delay(retryDelay(lastError, attempt))
        }

        throw TranslationFailure(lastError ?: TranslationError.Auth(provider, "no usable API key"))
    }

    /**
     * Emits the log events of one request. Every call is a no-op without a
     * listener, and a throwing listener must never break a translation.
     */
    private inner class RequestLog(private val context: TranslationLogContext?) {
        private val requestId =
            "${provider.name.lowercase()}-${Random.nextLong().toULong().toString(16)}"
        private val started: TimeMark = timeSource.markNow()
        private var attemptStarted: TimeMark = started

        fun running(attempt: Int, rotated: KeyRotator.RotatedKey) {
            attemptStarted = timeSource.markNow()
            emit(attempt, rotated, null, TranslationLogOutcome.RUNNING, null)
        }

        fun success(attempt: Int, rotated: KeyRotator.RotatedKey, status: Int) =
            emit(attempt, rotated, status, TranslationLogOutcome.SUCCESS, null, final = true)

        fun cancelled(attempt: Int, rotated: KeyRotator.RotatedKey) =
            emit(attempt, rotated, null, TranslationLogOutcome.CANCELLED, null, final = true)

        fun failed(
            attempt: Int,
            rotated: KeyRotator.RotatedKey?,
            status: Int?,
            error: TranslationError?,
            final: Boolean = false,
        ) {
            val outcome = if (isTimeout(error)) {
                TranslationLogOutcome.TIMEOUT
            } else {
                TranslationLogOutcome.FAILED
            }
            emit(attempt, rotated, status, outcome, errorText(error, rotated?.key), final)
        }

        private fun emit(
            attempt: Int,
            rotated: KeyRotator.RotatedKey?,
            status: Int?,
            outcome: TranslationLogOutcome,
            error: String?,
            final: Boolean = false,
        ) {
            val listener = eventListener ?: return
            val event = TranslationLogEvent(
                requestId = requestId,
                provider = provider,
                model = logModel,
                keyIndex = if (keyless || rotated?.key == syntheticKey) {
                    null
                } else {
                    rotated?.index
                },
                keyLabel = if (keyless || rotated?.key == syntheticKey) {
                    null
                } else {
                    rotated?.let { maskedKeyLabel(it.index, it.key) }
                },
                host = logHost,
                units = context?.units ?: 0,
                chars = context?.chars ?: 0,
                attempt = attempt,
                httpStatus = status,
                durationMs = started.elapsedNow().inWholeMilliseconds,
                attemptDurationMs = attemptStarted.elapsedNow().inWholeMilliseconds,
                outcome = outcome,
                error = error,
                isFinal = final,
            )
            runCatching { listener.onEvent(event) }
        }
    }

    private fun isTimeout(error: TranslationError?): Boolean =
        error is TranslationError.Network &&
            error.message?.contains("timed out", ignoreCase = true) == true

    private fun errorText(error: TranslationError?, key: String?): String? {
        val raw = when (error) {
            null -> null
            is TranslationError.Auth -> error.message
            is TranslationError.RateLimited -> error.message
            is TranslationError.Quota -> error.message
            is TranslationError.InvalidRequest -> error.message
            is TranslationError.ContentBlocked -> error.finishReason
            is TranslationError.Truncated ->
                "expected ${error.expected} translations, got ${error.actual}"
            is TranslationError.InvalidResponse -> error.message
            is TranslationError.Network -> error.message
            is TranslationError.Server -> error.message ?: "HTTP ${error.status}"
            is TranslationError.LocalNetworkRequired -> "local network permission required"
            is TranslationError.CleartextNotAllowed -> "cleartext HTTP not allowed for this host"
            TranslationError.Cancelled -> "cancelled"
        }?.takeIf { it.isNotBlank() } ?: return null
        // The raw key must never reach a log, even inside a server message,
        // in plain, form-encoded or JSON-escaped form.
        var redacted = stripQuery(raw) ?: raw
        if (!key.isNullOrBlank()) {
            for (form in listOf(key, formEncoded(key), jsonEscaped(key))) {
                if (form.isNotEmpty()) redacted = redacted.replace(form, "••••")
            }
        }
        return redacted.replace(BEARER_PATTERN, "Bearer ••••").take(MAX_ERROR_CHARS)
    }

    /** Drops URL query strings (they can carry keys) from a message. */
    private fun stripQuery(message: String?): String? =
        message?.replace(QUERY_PATTERN, "?…")

    private fun formEncoded(value: String): String = buildString {
        for (byte in value.encodeToByteArray()) {
            val ch = byte.toInt().toChar()
            when {
                ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
                    ch == '-' || ch == '_' || ch == '.' || ch == '~' -> append(ch)
                ch == ' ' -> append('+')
                else -> {
                    append('%')
                    append(HEX[(byte.toInt() shr 4) and 0xF])
                    append(HEX[byte.toInt() and 0xF])
                }
            }
        }
    }

    private fun jsonEscaped(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun retryDelay(error: TranslationError?, attempt: Int): Duration =
        when (error) {
            is TranslationError.RateLimited ->
                error.retryAfter?.coerceAtMost(MAX_RETRY_DELAY) ?: backoff(attempt)
            else -> backoff(attempt)
        }

    private fun isInvalidKey(body: String): Boolean =
        INVALID_KEY_MARKERS.any { body.contains(it, ignoreCase = true) }

    private fun backoff(attempt: Int): Duration =
        (250L * (1 shl (attempt.coerceIn(1, 4) - 1))).milliseconds

    private companion object {
        val AUTH_COOLDOWN = 1.hours
        val MAX_RETRY_DELAY = 30.seconds
        const val MAX_ERROR_CHARS = 300
        val BEARER_PATTERN = Regex("""Bearer\s+\S+""", RegexOption.IGNORE_CASE)
        val QUERY_PATTERN = Regex("""\?[^\s"']*""")
        const val HEX = "0123456789ABCDEF"
        val INVALID_KEY_MARKERS = listOf(
            "api_key_invalid",
            "api key not valid",
            "invalid api key",
            "permission_denied",
        )
    }
}
