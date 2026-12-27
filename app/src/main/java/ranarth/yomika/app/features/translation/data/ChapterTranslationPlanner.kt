package ranarth.yomika.app.features.translation.data

import ranarth.yomika.data.library.bookKeyUrl
import ranarth.yomika.app.features.reader.document.BlockKind
import ranarth.yomika.app.features.reader.document.ReaderBlock
import ranarth.yomika.app.features.reader.document.ReaderDocument
import ranarth.yomika.app.features.settings.data.AppSettings
import ranarth.yomika.app.features.translation.domain.TranslationRequest
import ranarth.yomika.core.reader.html.ReaderHtmlParser
import ranarth.yomika.core.text.RegexRuleTarget
import ranarth.yomika.core.text.applyRulesFor
import ranarth.yomika.translator.GlossaryEntry
import ranarth.yomika.translator.LanguageCode
import ranarth.yomika.translator.PromptSpec
import ranarth.yomika.translator.ProviderId
import ranarth.yomika.translator.TranslationRevision
import ranarth.yomika.translator.TranslationUnit

/** One resolved translation mode + the prompt the reader/book page uses. */
data class ChapterTranslationConfig(
    val mode: TranslationMode,
    val prompt: PromptSpec?,
    val glossary: List<GlossaryEntry> = emptyList(),
)

/**
 * Single place that turns a parsed chapter (or its HTML) into the exact
 * TranslationRequest the reader and the book-list bulk action submit. Keeping
 * the parser, block filter, prompt and revision here means both paths persist
 * compatible translation rows for the same chapter.
 */
object ChapterTranslationPlanner {
    private val LLM_PROVIDERS = setOf(
        ProviderId.GEMINI,
        ProviderId.OPENAI,
        ProviderId.OPENAI_COMPATIBLE,
        ProviderId.ANTHROPIC,
    )

    /** Cache identity for persisted reader translations; bump with the parser. */
    const val PIPELINE_VERSION = "reader-1"

    /**
     * Placeholder source hash on a download-intent row: the body is not
     * downloaded yet, so the real block hash cannot be computed. The worker
     * replaces it before the first provider call; it never reaches COMPLETE.
     */
    const val PENDING_SOURCE_HASH = "PENDING"

    /**
     * Stable source identity for the translation cache. [List.hashCode] cannot
     * be used: [ReaderBlock] includes [BlockKind], and enum hash codes are
     * identity-based, so the key changed on every process start and the disk
     * cache never hit.
     */
    fun sourceHash(blocks: List<ReaderBlock>): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        blocks.forEach { block ->
            digest.update(block.id.index.toString().toByteArray())
            digest.update(0)
            digest.update(block.kind.name.toByteArray())
            digest.update(0)
            digest.update(block.original.toByteArray())
            digest.update(0)
            digest.update(block.imageRef.orEmpty().toByteArray())
            digest.update(0)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Same identity RoomTranslationCache stores; one place, no drift. */
    fun promptHash(prompt: PromptSpec?): String = promptHash(prompt, null)

    fun promptHash(config: ChapterTranslationConfig): String =
        promptHash(config.prompt, ProviderId.from(config.mode.provider), config.glossary)

    /**
     * A custom OpenAI-compatible response path changes what a response
     * means, so it joins the cache identity; blank (automatic parsing)
     * and other providers keep the historical hash and their cache rows.
     */
    fun promptHash(
        prompt: PromptSpec?,
        provider: ProviderId?,
        glossary: List<GlossaryEntry> = emptyList(),
    ): String {
        val base = prompt?.text.orEmpty() + "\u0000" + prompt?.version.orEmpty()
        val path = if (provider == ProviderId.OPENAI_COMPATIBLE) {
            AppSettings.openAiCompatibleResponsePath.trim()
        } else {
            ""
        }
        val glossaryId = glossary.joinToString("\u0001") {
            "${it.source}\u0002${it.replacement}"
        }
        // Deep Thinking / Translation Tuning / fallback models change the
        // output, so they join the cache identity for LLM providers when
        // set. Tuning and fallbacks are per provider: only the active
        // provider's pair counts, so editing another provider's rows does
        // not invalidate this provider's cached chapters. The join shape
        // is unchanged from the OpenAI-compatible-only era, so existing
        // cache rows keep their hash when nothing new is set.
        val providerTuning = when (provider) {
            ProviderId.GEMINI -> AppSettings.geminiTranslationTuningExtraBody to
                AppSettings.geminiFallbackModels
            ProviderId.OPENAI -> AppSettings.openAiTranslationTuningExtraBody to
                AppSettings.openAiFallbackModels
            ProviderId.OPENAI_COMPATIBLE -> AppSettings.translationTuningExtraBody to
                AppSettings.openAiCompatibleFallbackModels
            ProviderId.ANTHROPIC -> AppSettings.anthropicTranslationTuningExtraBody to
                AppSettings.anthropicFallbackModels
            else -> "" to ""
        }
        val tuning = if (provider in LLM_PROVIDERS) {
            listOf(
                AppSettings.deepThinkingEffort.trim(),
                listOf(
                    providerTuning.first.trim(),
                    providerTuning.second.trim(),
                ).filter { it.isNotEmpty() }.joinToString("\u0000"),
            ).filter { it.isNotEmpty() }.joinToString("\u0000")
        } else {
            ""
        }
        val text = base +
            (if (path.isEmpty()) "" else "\u0000" + path) +
            (if (tuning.isEmpty()) "" else "\u0000" + tuning) +
            (if (glossaryId.isEmpty()) "" else "\u0000" + glossaryId)
        return java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.encodeToByteArray())
            .joinToString("") { "%02x".format(it) }
    }


    /** The active book config, or null when the pair/provider is not usable. */
    fun config(bookUrl: String, mode: TranslationMode?): ChapterTranslationConfig? {
        if (mode == null || !mode.hasPair) return null
        if (ProviderId.from(mode.provider) == null) return null
        if (runCatching { LanguageCode.parse(mode.target) }.getOrNull() == null) return null
        val actualUrl = bookKeyUrl(bookUrl)
        val novelPrompt = AppSettings.novelPrompts.firstOrNull {
            it.bookUrl == bookUrl || it.bookUrl == actualUrl
        }
        val prompt = composePrompt(
            base = AppSettings.activePrompt,
            override = novelPrompt?.prompt.orEmpty(),
            append = novelPrompt?.append == true,
        )
        return ChapterTranslationConfig(
            mode = mode,
            prompt = prompt,
            glossary = AppSettings.effectiveGlossary(bookUrl).map { it.toEntry() },
        )
    }

    fun request(document: ReaderDocument, config: ChapterTranslationConfig): TranslationRequest? {
        val body = document.bodyBlocks()
        return request(
            bookUrl = document.bookUrl,
            chapterUrl = document.chapterUrl,
            blocks = body,
            config = config,
            // Hash every parsed block, not only the units: requestFromHtml
            // parses the same document and must hit the same cache row.
            sourceHash = sourceHash(document.blocks),
        )
    }

    fun requestFromHtml(
        bookUrl: String,
        chapterUrl: String,
        html: String,
        config: ChapterTranslationConfig,
    ): TranslationRequest? {
        // Match the reader pipeline: cleanup rules are applied before the
        // request is built, so a translated unit is keyed to the same source
        // text the reader shows.
        val rules = AppSettings.effectiveRules(bookUrl)
        val blocks = ReaderHtmlParser.parseDocument(html, chapterUrl)
            .map { block ->
                block.copy(
                    original = applyRulesFor(rules, block.original, RegexRuleTarget.Original),
                )
            }
        return request(
            bookUrl = bookUrl,
            chapterUrl = chapterUrl,
            blocks = blocks,
            config = config,
            sourceHash = sourceHash(blocks),
        )
    }

    fun request(
        bookUrl: String,
        chapterUrl: String,
        blocks: List<ReaderBlock>,
        config: ChapterTranslationConfig,
        sourceHash: String = sourceHash(blocks),
    ): TranslationRequest? {
        val mode = config.mode
        if (!mode.hasPair) return null
        val provider = ProviderId.from(mode.provider) ?: return null
        val target = runCatching { LanguageCode.parse(mode.target) }.getOrNull() ?: return null
        val source = runCatching { LanguageCode.parse(mode.source) }.getOrNull()
        val units = blocks
            .filter { it.kind == BlockKind.Heading || it.kind == BlockKind.Paragraph }
            .mapNotNull { block ->
                block.original.trim().takeIf { it.isNotEmpty() }?.let {
                    TranslationUnit(id = block.id.index.toString(), text = it)
                }
            }
        if (units.isEmpty()) return null
        return TranslationRequest(
            bookId = bookUrl.hashCode().toLong(),
            bookUrl = bookUrl,
            chapterUrl = chapterUrl,
            units = units,
            source = source,
            target = target,
            provider = provider,
            prompt = config.prompt,
            glossary = config.glossary,
            revision = TranslationRevision(
                sourceHash = sourceHash,
                pipelineVersion = PIPELINE_VERSION,
            ),
        )
    }
}
