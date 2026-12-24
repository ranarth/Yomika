package ranarth.yomika.app.features.translation.data

import android.content.Context
import ranarth.yomika.app.features.settings.data.AppSettings
import ranarth.yomika.app.features.translation.domain.TranslationRequest
import ranarth.yomika.translator.TranslationUnit
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One translated block kept for resume; [sourceHash] guards stale reuse. */
@Serializable
data class PartialTranslationBlock(
    val sourceHash: String,
    val text: String,
    val updatedAt: Long,
)

/** Partial progress for one chapter translation identity. */
@Serializable
data class PartialTranslationEntry(
    val key: String,
    val updatedAt: Long,
    val blocks: Map<String, PartialTranslationBlock> = emptyMap(),
)

@Serializable
private data class PartialTranslationFile(
    val entries: List<PartialTranslationEntry> = emptyList(),
)

/**
 * Identity of a resumable chapter translation. Mirrors the Room cache
 * identity (chapter, language pair, provider, prompt hash incl. response
 * path, source revision, pipeline) so a config change never resumes blocks
 * translated under another configuration.
 */
fun partialTranslationKey(request: TranslationRequest): String {
    val promptHash = ChapterTranslationPlanner.promptHash(request.prompt, request.provider, request.glossary)
    return sha256Hex(
        listOf(
            request.bookUrl,
            request.chapterUrl,
            request.source?.value.orEmpty(),
            request.target.value,
            request.provider.name,
            promptHash,
            request.revision.sourceHash,
            request.revision.pipelineVersion,
        ).joinToString("\u0000"),
    )
}

internal fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(text.encodeToByteArray())
        .joinToString("") { "%02x".format(it) }

/**
 * File-backed store for *partial* chapter translations, deliberately kept
 * separate from the Room table that holds COMPLETE translations: clearing
 * this cache can never delete a finished translation. Entries expire after
 * [ttlMs] and the store keeps at most [maxEntries] chapters, oldest first
 * out. All operations run on IO under a lock; writes are atomic via a
 * temp file + rename.
 */
class PartialTranslationStore(
    private val file: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val ttlMs: () -> Long = { DEFAULT_TTL_MS },
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private var entries: MutableMap<String, PartialTranslationEntry>? = null
    private var corruptDetected = false

    private val _blockCount = MutableStateFlow(0)
    val blockCount: StateFlow<Int> = _blockCount.asStateFlow()

    /**
     * Valid cached blocks for [units]: a block is reused only when its
     * stored source hash still matches the unit text, the text is not
     * blank or an error marker, and it has not expired. Invalid blocks
     * are dropped and counted by miss reason for observability.
     */
    suspend fun loadValid(key: String, units: List<TranslationUnit>): PartialLoadResult =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val all = loadLocked()
                val entry = all[key]
                if (entry == null) {
                    val reason = if (corruptDetected) MISS_CORRUPT else MISS_MISSING
                    corruptDetected = false
                    return@synchronized PartialLoadResult(
                        emptyMap(),
                        mapOf(reason to units.size),
                    )
                }
                val cutoff = now() - ttlMs()
                val valid = LinkedHashMap<Int, String>()
                val kept = LinkedHashMap<String, PartialTranslationBlock>()
                val misses = LinkedHashMap<String, Int>()
                fun miss(reason: String) {
                    misses[reason] = (misses[reason] ?: 0) + 1
                }
                for (unit in units) {
                    val index = unit.id.toIntOrNull() ?: continue
                    val block = entry.blocks[unit.id]
                    if (block == null) {
                        miss(MISS_MISSING)
                        continue
                    }
                    when {
                        block.updatedAt < cutoff -> miss(MISS_EXPIRED)
                        block.text.isBlank() -> miss(MISS_BLANK)
                        isErrorMarker(block.text) -> miss(MISS_ERROR_MARKER)
                        block.sourceHash != sha256Hex(unit.text) ->
                            miss(MISS_HASH_CHANGED)
                        else -> {
                            valid[index] = block.text
                            kept[unit.id] = block
                        }
                    }
                }
                if (kept.size != entry.blocks.size) {
                    if (kept.isEmpty()) all.remove(key)
                    else all[key] = entry.copy(blocks = kept)
                    persistLocked(all)
                }
                PartialLoadResult(valid, misses)
            }
        }

    /** Merges newly translated [translations] into the entry for [key]. */
    suspend fun save(
        key: String,
        units: List<TranslationUnit>,
        translations: Map<Int, String>,
    ) {
        if (translations.isEmpty()) return
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val all = loadLocked()
                val timestamp = now()
                val blocks = LinkedHashMap(all[key]?.blocks.orEmpty())
                for (unit in units) {
                    val index = unit.id.toIntOrNull() ?: continue
                    val text = translations[index]
                        ?.takeIf { it.isNotBlank() && !isErrorMarker(it) } ?: continue
                    blocks[unit.id] = PartialTranslationBlock(
                        sourceHash = sha256Hex(unit.text),
                        text = text,
                        updatedAt = timestamp,
                    )
                }
                if (blocks.isEmpty()) return@synchronized
                all[key] = PartialTranslationEntry(key, timestamp, blocks)
                pruneLocked(all)
                persistLocked(all)
            }
        }
    }

    /** Drops one chapter's partial progress (after it completes). */
    suspend fun clear(key: String) {
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val all = loadLocked()
                if (all.remove(key) != null) persistLocked(all)
            }
        }
    }

    /** Drops every partial entry. COMPLETE translations are not here. */
    suspend fun clearAll() {
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                entries = mutableMapOf()
                persistLocked(entries!!)
            }
        }
    }

    suspend fun refreshCount() {
        withContext(Dispatchers.IO) {
            synchronized(lock) { publishCountLocked(loadLocked()) }
        }
    }

    private fun loadLocked(): MutableMap<String, PartialTranslationEntry> {
        entries?.let { return it }
        val loaded = try {
            if (file.isFile) {
                json.decodeFromString<PartialTranslationFile>(file.readText())
                    .entries.associateBy { it.key }.toMutableMap()
            } else {
                mutableMapOf()
            }
        } catch (error: Exception) {
            // A corrupt partial cache is disposable by design.
            corruptDetected = true
            mutableMapOf()
        }
        entries = loaded
        pruneLocked(loaded)
        publishCountLocked(loaded)
        return loaded
    }

    private fun pruneLocked(all: MutableMap<String, PartialTranslationEntry>) {
        val cutoff = now() - ttlMs()
        val iterator = all.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next().value
            val fresh = entry.blocks.filterValues { it.updatedAt >= cutoff }
            when {
                fresh.isEmpty() -> iterator.remove()
                fresh.size != entry.blocks.size ->
                    all[entry.key] = entry.copy(blocks = fresh)
            }
        }
        if (all.size > maxEntries) {
            all.values.sortedBy { it.updatedAt }
                .take(all.size - maxEntries)
                .forEach { all.remove(it.key) }
        }
    }

    private fun persistLocked(all: Map<String, PartialTranslationEntry>) {
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(PartialTranslationFile(all.values.toList())))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (error: Exception) {
            // Losing partial progress only costs a re-translation.
        }
        publishCountLocked(all)
    }

    private fun publishCountLocked(all: Map<String, PartialTranslationEntry>) {
        _blockCount.value = all.values.sumOf { it.blocks.size }
    }

    companion object {
        const val DEFAULT_TTL_MS: Long = 24L * 60 * 60 * 1000
        const val DEFAULT_MAX_ENTRIES: Int = 200
        const val MISS_MISSING = "missing"
        const val MISS_EXPIRED = "expired"
        const val MISS_BLANK = "blank"
        const val MISS_ERROR_MARKER = "error_marker"
        const val MISS_HASH_CHANGED = "hash_changed"
        const val MISS_CORRUPT = "corrupt"
    }
}

/**
 * Process-wide partial cache. Two TranslationGraphs exist (reader +
 * browser), so the store is a singleton both share, like the log store.
 */
object PartialTranslationCache {
    private const val FILE_NAME = "partial-translation-cache.json"

    @Volatile
    private var store: PartialTranslationStore? = null

    fun init(context: Context) {
        if (store == null) {
            synchronized(this) {
                if (store == null) {
                    store = PartialTranslationStore(
                        File(context.applicationContext.filesDir, FILE_NAME),
                        ttlMs = {
                            AppSettings.partialCacheTtlMinutes
                                .coerceIn(20, 4_320) * 60_000L
                        },
                    )
                }
            }
        }
    }

    fun require(): PartialTranslationStore =
        store ?: error("PartialTranslationCache.init not called")

    fun blockCount(): StateFlow<Int> = require().blockCount
}

/** Result of a partial-cache lookup: reused blocks plus miss reasons. */
data class PartialLoadResult(
    val blocks: Map<Int, String>,
    val missReasons: Map<String, Int> = emptyMap(),
)

/**
 * Conservative error-marker check: provider error text must never be
 * cached or reused as a translation. Only unambiguous prefixes match.
 */
internal fun isErrorMarker(text: String): Boolean {
    val normalized = text.trim().lowercase()
    return normalized.startsWith("[error") ||
        normalized.startsWith("error:") ||
        normalized.startsWith("error -") ||
        normalized.startsWith("failed:") ||
        normalized.startsWith("translation failed") ||
        normalized.startsWith("terjemahan gagal")
}
