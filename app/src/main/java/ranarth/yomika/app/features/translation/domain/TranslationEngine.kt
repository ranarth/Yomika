package ranarth.yomika.app.features.translation.domain

import ranarth.yomika.core.api.Outcome
import ranarth.yomika.translator.BatchTranslationRequest
import ranarth.yomika.translator.GlossaryEntry
import ranarth.yomika.translator.LanguageCode
import ranarth.yomika.translator.MetadataTranslationRequest
import ranarth.yomika.translator.PromptSpec
import ranarth.yomika.translator.ProviderId
import ranarth.yomika.translator.TranslationManager
import ranarth.yomika.translator.TranslationRevision
import ranarth.yomika.translator.TranslationScope
import ranarth.yomika.translator.TranslationUnit

/** One chapter translation job, independent of the translator library types. */
data class TranslationRequest(
    val bookId: Long,
    val bookUrl: String,
    val chapterUrl: String,
    val units: List<TranslationUnit>,
    val source: LanguageCode?,
    val target: LanguageCode,
    val provider: ProviderId,
    val prompt: PromptSpec?,
    val glossary: List<GlossaryEntry> = emptyList(),
    val revision: TranslationRevision,
    // FULL also translates metadata; the character pipeline stays STANDARD.
    val scope: TranslationScope = TranslationScope.STANDARD,
)

data class ChapterTranslationResult(
    val translations: Map<Int, String>,
    val provider: ProviderId,
    val model: String?,
)

/** One metadata batch (title/synopsis/chapter titles) of a book. */
data class MetadataRequest(
    val bookId: Long,
    val key: String,
    val units: List<TranslationUnit>,
    val source: LanguageCode?,
    val target: LanguageCode,
    val provider: ProviderId,
    val prompt: PromptSpec?,
    val glossary: List<GlossaryEntry> = emptyList(),
)

data class MetadataTranslationResult(
    val translations: Map<Int, String>,
    val provider: ProviderId,
    val model: String?,
)

interface TranslationEngine {
    suspend fun translateChapter(request: TranslationRequest): Outcome<ChapterTranslationResult>

    /** Metadata path: the library guarantees free-only providers here. */
    suspend fun translateMetadata(request: MetadataRequest): Outcome<MetadataTranslationResult>
}

/** Adapts [TranslationManager] to the reader's block-indexed contract. */
class ManagerTranslationEngine(
    private val managerProvider: () -> TranslationManager,
) : TranslationEngine {
    private val manager: TranslationManager get() = managerProvider()

    override suspend fun translateChapter(
        request: TranslationRequest,
    ): Outcome<ChapterTranslationResult> =
        when (
            val result = manager.translateBatch(
                BatchTranslationRequest(
                    bookId = request.bookId,
                    chapterKey = request.chapterUrl,
                    units = request.units,
                    source = request.source,
                    target = request.target,
                    provider = request.provider,
                    prompt = request.prompt,
                    glossary = request.glossary,
                    scope = request.scope,
                    revision = request.revision,
                ),
            )
        ) {
            is Outcome.Ok -> Outcome.Ok(
                ChapterTranslationResult(
                    translations = result.value.translations.toIndexTranslations(),
                    provider = result.value.provider,
                    model = result.value.model,
                ),
            )
            is Outcome.Err -> result
        }

    override suspend fun translateMetadata(
        request: MetadataRequest,
    ): Outcome<MetadataTranslationResult> =
        when (
            val result = manager.translateMetadata(
                MetadataTranslationRequest(
                    bookId = request.bookId,
                    key = request.key,
                    units = request.units,
                    source = request.source,
                    target = request.target,
                    provider = request.provider,
                    prompt = request.prompt,
                    glossary = request.glossary,
                ),
            )
        ) {
            is Outcome.Ok -> Outcome.Ok(
                MetadataTranslationResult(
                    translations = result.value.translations.toIndexTranslations(),
                    provider = result.value.provider,
                    model = result.value.model,
                ),
            )
            is Outcome.Err -> result
        }
}

private fun Map<String, String>.toIndexTranslations(): Map<Int, String> =
    mapNotNull { (id, text) -> id.toIntOrNull()?.let { index -> index to text } }.toMap()
