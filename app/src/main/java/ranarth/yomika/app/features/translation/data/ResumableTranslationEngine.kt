package ranarth.yomika.app.features.translation.data

import ranarth.yomika.app.features.settings.data.AppSettings
import ranarth.yomika.app.features.translation.domain.ChapterTranslationResult
import ranarth.yomika.app.features.translation.domain.MetadataRequest
import ranarth.yomika.app.features.translation.domain.MetadataTranslationResult
import ranarth.yomika.app.features.translation.domain.TranslationEngine
import ranarth.yomika.app.features.translation.domain.TranslationRequest
import ranarth.yomika.core.api.Outcome
import ranarth.yomika.core.log.MiruLog
import ranarth.yomika.translator.TranslationUnit

/**
 * Makes chapter translation resumable, MiruProxy-style: the chapter is
 * translated chunk by chunk and every successful chunk is persisted to the
 * partial cache immediately. If a later chunk fails (or the process dies),
 * the next attempt reuses the valid cached blocks and only re-translates
 * the missing ones; once every block is present the merged result is
 * returned and the partial entry is dropped. Completed translations live
 * in Room and are never touched here.
 */
class ResumableTranslationEngine(
    private val delegate: TranslationEngine,
    private val store: () -> PartialTranslationStore = { PartialTranslationCache.require() },
    private val chunkChars: () -> Int = {
        AppSettings.maxCharsPerRequest.takeIf { it > 0 } ?: DEFAULT_CHUNK_CHARS
    },
) : TranslationEngine {

    override suspend fun translateChapter(
        request: TranslationRequest,
    ): Outcome<ChapterTranslationResult> {
        // Block-indexed units only; anything else keeps the direct path.
        if (request.units.isEmpty() || request.units.any { it.id.toIntOrNull() == null }) {
            return delegate.translateChapter(request)
        }
        val partial = store()
        val key = partialTranslationKey(request)
        val total = request.units.size
        val merged = LinkedHashMap<Int, String>()
        val loaded = partial.loadValid(key, request.units)
        merged.putAll(loaded.blocks)
        val fromCache = merged.size
        if (fromCache > 0) {
            TranslationLogStore.recordCacheHit(
                provider = request.provider,
                units = fromCache,
                chars = request.units
                    .filter { merged.containsKey(it.id.toInt()) }
                    .sumOf { it.text.length },
            )
        }
        val missing = request.units.filter { !merged.containsKey(it.id.toInt()) }
        MiruLog.event(
            "translation",
            "partial-cache",
            "chapter" to request.chapterUrl.hashCode().toString(16),
            "cache_hits" to fromCache,
            "missing" to missing.size,
            "total" to total,
            "miss_reasons" to loaded.missReasons.entries
                .joinToString(",") { "${it.key}=${it.value}" },
        )
        if (missing.isEmpty()) {
            partial.clear(key)
            return Outcome.Ok(
                ChapterTranslationResult(merged, request.provider, model = null),
            )
        }

        var provider = request.provider
        var model: String? = null
        var newlyTranslated = 0
        val chunks = chunkUnits(missing, chunkChars().coerceAtLeast(MIN_CHUNK_CHARS))
        for ((chunkIndex, chunk) in chunks.withIndex()) {
            when (val outcome = delegate.translateChapter(request.copy(units = chunk))) {
                is Outcome.Ok -> {
                    val valid = outcome.value.translations
                        .filterValues { it.isNotBlank() && !isErrorMarker(it) }
                    // Persist before moving on: a failure in a later chunk
                    // (or a process kill) keeps this progress.
                    partial.save(key, chunk, valid)
                    merged.putAll(valid)
                    newlyTranslated += valid.size
                    provider = outcome.value.provider
                    model = outcome.value.model ?: model
                    MiruLog.event(
                        "translation",
                        "partial-cache-progress",
                        "chapter" to request.chapterUrl.hashCode().toString(16),
                        "chunk" to "${chunkIndex + 1}/${chunks.size}",
                        "done" to merged.size,
                        "total" to total,
                    )
                    if (valid.size < chunk.size) {
                        // The provider answered without every block; keep
                        // what arrived and fail so a retry resumes the rest.
                        val failed = chunk.map { it.id.toInt() }
                            .filter { !valid.containsKey(it) }
                        logFailure(request, fromCache, newlyTranslated, total, failed)
                        return Outcome.Err(
                            ranarth.yomika.translator.TranslationError.InvalidResponse(
                                request.provider,
                                "missing blocks $failed",
                            ),
                        )
                    }
                }
                is Outcome.Err -> {
                    logFailure(
                        request,
                        fromCache,
                        newlyTranslated,
                        total,
                        chunk.map { it.id.toInt() },
                    )
                    return outcome
                }
            }
        }

        partial.clear(key)
        MiruLog.event(
            "translation",
            "partial-cache-complete",
            "chapter" to request.chapterUrl.hashCode().toString(16),
            "cache_hits" to fromCache,
            "translated_new" to newlyTranslated,
            "failed_chunks" to 0,
            "committed_to_final" to true,
            "total" to total,
        )
        return Outcome.Ok(ChapterTranslationResult(merged, provider, model))
    }

    override suspend fun translateMetadata(
        request: MetadataRequest,
    ): Outcome<MetadataTranslationResult> = delegate.translateMetadata(request)

    private fun logFailure(
        request: TranslationRequest,
        fromCache: Int,
        newlyTranslated: Int,
        total: Int,
        failedBlocks: List<Int>,
    ) {
        MiruLog.event(
            "translation",
            "partial-cache-failed",
            "chapter" to request.chapterUrl.hashCode().toString(16),
            "cache_hits" to fromCache,
            "translated_new" to newlyTranslated,
            "done" to fromCache + newlyTranslated,
            "total" to total,
            "failed_chunks" to 1,
            "failed_blocks" to failedBlocks.joinToString(","),
            "committed_to_final" to false,
        )
    }

    companion object {
        const val DEFAULT_CHUNK_CHARS: Int = 4_000
        const val MIN_CHUNK_CHARS: Int = 256
    }
}

/** Groups units into chunks whose total text stays within [maxChars]. */
internal fun chunkUnits(
    units: List<TranslationUnit>,
    maxChars: Int,
): List<List<TranslationUnit>> {
    val chunks = mutableListOf<List<TranslationUnit>>()
    var current = mutableListOf<TranslationUnit>()
    var length = 0
    for (unit in units) {
        val cost = unit.text.length + UNIT_OVERHEAD
        if (current.isNotEmpty() && length + cost > maxChars) {
            chunks += current
            current = mutableListOf()
            length = 0
        }
        current += unit
        length += cost
    }
    if (current.isNotEmpty()) chunks += current
    return chunks
}

private const val UNIT_OVERHEAD = 16
