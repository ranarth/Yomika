package ranarth.yomika.app.features.translation.data

import android.content.Context
import ranarth.yomika.app.features.settings.data.AppSettings
import ranarth.yomika.core.log.MiruLog
import ranarth.yomika.translator.ProviderId
import ranarth.yomika.translator.TranslationEventListener
import ranarth.yomika.translator.TranslationLogEvent
import ranarth.yomika.translator.TranslationLogOutcome
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One attempt inside a [TranslationLogEntry] (retry / key rotation). */
@Serializable
data class TranslationLogAttempt(
    val attempt: Int,
    val keyLabel: String? = null,
    val httpStatus: Int? = null,
    val durationMs: Long? = null,
    val outcome: String = TranslationLogOutcome.RUNNING.name,
    val error: String? = null,
)

/**
 * One translation request in the in-app log. Key material is only ever the
 * masked label (`#2 ••••wxyz`) the translator emitted.
 */
@Serializable
data class TranslationLogEntry(
    val id: String,
    val timestampMs: Long,
    val provider: String,
    val model: String? = null,
    val keyLabel: String? = null,
    val host: String? = null,
    val units: Int = 0,
    val chars: Int = 0,
    val outcome: String = TranslationLogOutcome.RUNNING.name,
    val httpStatus: Int? = null,
    val durationMs: Long? = null,
    val error: String? = null,
    val attempts: List<TranslationLogAttempt> = emptyList(),
)

/**
 * Process-wide translation log (MiruProxy-style): the translator emits an
 * event per attempt, this store upserts one entry per request, newest
 * first, capped and persisted as JSON in filesDir. Running entries are kept
 * in memory only; a leftover running entry found on disk after a restart is
 * shown as cancelled. Two TranslationGraphs exist (reader + browser), so
 * the store is a singleton both feed into.
 */
object TranslationLogStore {
    private const val MAX_ENTRIES = 300
    private const val FILE_NAME = "translation-logs.json"

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var file: File? = null
    private var writeJob: Job? = null
    private val clearedRunningIds = mutableSetOf<String>()
    private val cacheSequence = AtomicLong(0)

    private val _entries = MutableStateFlow<List<TranslationLogEntry>>(emptyList())
    val entries: StateFlow<List<TranslationLogEntry>> = _entries.asStateFlow()

    val listener = TranslationEventListener { event -> onEvent(event) }

    /** Loads persisted entries once, off the caller's thread. */
    fun init(context: Context) {
        val target = synchronized(lock) {
            if (file != null) return
            File(context.applicationContext.filesDir, FILE_NAME).also { file = it }
        }
        ioScope.launch {
            val loaded = runCatching {
                if (target.isFile) {
                    json.decodeFromString<List<TranslationLogEntry>>(target.readText())
                } else {
                    emptyList()
                }
            }.getOrDefault(emptyList()).map { entry ->
                if (entry.outcome == TranslationLogOutcome.RUNNING.name) {
                    entry.copy(outcome = TranslationLogOutcome.CANCELLED.name)
                } else {
                    entry
                }
            }
            synchronized(lock) {
                val current = _entries.value
                val currentIds = current.map { it.id }.toSet()
                _entries.value = (current + loaded.filterNot { it.id in currentIds })
                    .take(MAX_ENTRIES)
            }
        }
    }

    fun onEvent(event: TranslationLogEvent) {
        // Recording follows the Logs FAB toggle (off by default): no entry,
        // no persistence, no MiruLog line. The resumable partial cache is
        // separate and unaffected.
        if (!AppSettings.translationLogsFabEnabled) return
        var settled: TranslationLogEntry? = null
        synchronized(lock) {
            if (event.requestId in clearedRunningIds) {
                if (event.isFinal) clearedRunningIds.remove(event.requestId)
                return
            }
            val current = _entries.value
            val existing = current.firstOrNull { it.id == event.requestId }
            val attempt = TranslationLogAttempt(
                attempt = event.attempt,
                keyLabel = event.keyLabel,
                httpStatus = event.httpStatus,
                durationMs = event.attemptDurationMs,
                outcome = event.outcome.name,
                error = event.error,
            )
            val attempts = when {
                existing == null -> listOf(attempt)
                existing.attempts.any { it.attempt == event.attempt } ->
                    existing.attempts.map { if (it.attempt == event.attempt) attempt else it }
                else -> existing.attempts + attempt
            }
            val entry = TranslationLogEntry(
                id = event.requestId,
                timestampMs = existing?.timestampMs ?: System.currentTimeMillis(),
                provider = event.provider.name,
                model = event.model ?: existing?.model,
                keyLabel = event.keyLabel ?: existing?.keyLabel,
                host = event.host ?: existing?.host,
                units = if (event.units > 0) event.units else existing?.units ?: 0,
                chars = if (event.chars > 0) event.chars else existing?.chars ?: 0,
                // A failed attempt that will be retried stays running.
                outcome = if (
                    !event.isFinal &&
                    (event.outcome == TranslationLogOutcome.FAILED ||
                        event.outcome == TranslationLogOutcome.TIMEOUT)
                ) {
                    TranslationLogOutcome.RUNNING.name
                } else {
                    event.outcome.name
                },
                httpStatus = event.httpStatus ?: existing?.httpStatus,
                durationMs = event.durationMs ?: existing?.durationMs,
                error = event.error,
                attempts = attempts,
            )
            _entries.value = (listOf(entry) + current.filterNot { it.id == entry.id })
                .take(MAX_ENTRIES)
            if (event.isFinal) settled = entry
        }
        settled?.let { entry ->
            schedulePersist()
            MiruLog.event(
                "translation",
                "request",
                "provider" to event.provider,
                "model" to event.model,
                "key" to event.keyLabel,
                "host" to event.host,
                "units" to entry.units,
                "chars" to entry.chars,
                "attempt" to event.attempt,
                "status" to event.httpStatus,
                "duration_ms" to event.durationMs,
                "outcome" to event.outcome,
            )
        }
    }

    /** A chapter served from the translation cache, MiruProxy "Cache" style. */
    fun recordCacheHit(provider: ProviderId, units: Int, chars: Int) {
        onEvent(
            TranslationLogEvent(
                requestId = "cache-${System.nanoTime()}-${cacheSequence.incrementAndGet()}",
                provider = provider,
                units = units,
                chars = chars,
                outcome = TranslationLogOutcome.CACHE,
                durationMs = 0,
                attemptDurationMs = 0,
                isFinal = true,
            ),
        )
    }

    fun clear() {
        synchronized(lock) {
            clearedRunningIds += _entries.value
                .filter { it.outcome == TranslationLogOutcome.RUNNING.name }
                .map { it.id }
            if (clearedRunningIds.size > MAX_ENTRIES) {
                val keep = clearedRunningIds.toList().takeLast(MAX_ENTRIES)
                clearedRunningIds.clear()
                clearedRunningIds += keep
            }
            _entries.value = emptyList()
        }
        schedulePersist()
    }

    /** Conflated async write: only the newest snapshot reaches disk. */
    private fun schedulePersist() {
        val target = synchronized(lock) { file } ?: return
        writeJob?.cancel()
        writeJob = ioScope.launch {
            val settled = synchronized(lock) {
                _entries.value.filter {
                    it.outcome != TranslationLogOutcome.RUNNING.name
                }
            }
            runCatching {
                val tmp = File(target.parentFile, "$FILE_NAME.tmp")
                tmp.writeText(json.encodeToString(settled))
                if (!tmp.renameTo(target)) {
                    target.writeText(json.encodeToString(settled))
                    tmp.delete()
                }
            }
        }
    }
}
