package ranarth.yomika.translator

import ranarth.yomika.core.api.MiruError
import ranarth.yomika.core.api.Outcome
import ranarth.yomika.translator.internal.GlossaryMasker
import ranarth.yomika.translator.internal.KtorTranslationHttpClient
import ranarth.yomika.translator.internal.ProviderRequest
import ranarth.yomika.translator.internal.TranslationProvider
import ranarth.yomika.translator.internal.renderPrompt
import ranarth.yomika.translator.internal.stableHash
import ranarth.yomika.translator.provider.AnthropicProvider
import ranarth.yomika.translator.provider.DeepLProvider
import ranarth.yomika.translator.provider.GeminiProvider
import ranarth.yomika.translator.provider.GoogleFreeProvider
import ranarth.yomika.translator.provider.GooglePaProvider
import ranarth.yomika.translator.provider.OpenAiCompatibleProvider
import ranarth.yomika.translator.provider.OpenAiProvider
import ranarth.yomika.translator.provider.YandexCloudProvider
import ranarth.yomika.translator.provider.YandexFreeProvider
import ranarth.yomika.translator.provider.YandexPageProvider
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlin.time.TimeSource

class TranslationManagerImpl(
    private val http: TranslationHttpClient,
    configs: List<TranslationProviderConfig>,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val detectProvider: ProviderId = ProviderId.GOOGLE_FREE,
    eventListener: TranslationEventListener? = null,
) : TranslationManager {
    constructor(
        client: HttpClient,
        configs: List<TranslationProviderConfig>,
        timeSource: TimeSource = TimeSource.Monotonic,
        detectProvider: ProviderId = ProviderId.GOOGLE_FREE,
        eventListener: TranslationEventListener? = null,
    ) : this(KtorTranslationHttpClient(client), configs, timeSource, detectProvider, eventListener)

    // A manager-level listener applies to every provider whose config does
    // not carry its own.
    private val effectiveConfigs: List<TranslationProviderConfig> =
        if (eventListener == null) {
            configs
        } else {
            configs.map { config ->
                if (config.eventListener == null) {
                    config.copy(eventListener = eventListener)
                } else {
                    config
                }
            }
        }

    private val providers: Map<ProviderId, TranslationProvider> =
        effectiveConfigs.associate { config ->
            config.provider to when (config.provider) {
                ProviderId.GOOGLE_PA -> GooglePaProvider(http, config, timeSource)
                ProviderId.GOOGLE_FREE -> GoogleFreeProvider(http, config, timeSource)
                ProviderId.GEMINI -> GeminiProvider(http, config, timeSource)
                ProviderId.OPENAI -> OpenAiProvider(http, config, timeSource)
                ProviderId.OPENAI_COMPATIBLE ->
                    OpenAiCompatibleProvider(http, config, timeSource)
                ProviderId.ANTHROPIC -> AnthropicProvider(http, config, timeSource)
                ProviderId.DEEPL -> DeepLProvider(http, config, timeSource)
                ProviderId.YANDEX_CLOUD -> YandexCloudProvider(http, config, timeSource)
                ProviderId.YANDEX_FREE -> YandexFreeProvider(http, config, timeSource)
                ProviderId.YANDEX_PA -> YandexPageProvider(http, config, timeSource)
            }
        }

    override suspend fun translateBatch(
        request: BatchTranslationRequest,
    ): Outcome<BatchTranslationResult> = executeBatch(
        units = request.units,
        source = request.source,
        target = request.target,
        provider = request.provider,
        prompt = request.prompt,
        glossary = request.glossary,
    )

    override suspend fun translateMetadata(
        request: MetadataTranslationRequest,
    ): Outcome<BatchTranslationResult> {
        // Metadata never spends LLM or paid providers: a free selection is
        // honored, anything else walks the free chain. When everything fails
        // the last error is returned.
        val chain = if (request.provider in FREE_PROVIDERS) {
            listOf(request.provider)
        } else {
            FREE_PROVIDER_ORDER
        }
        var lastError: MiruError? = null
        for (providerId in chain) {
            when (
                val result = executeBatch(
                    units = request.units,
                    source = request.source,
                    target = request.target,
                    provider = providerId,
                    prompt = request.prompt,
                    glossary = request.glossary,
                )
            ) {
                is Outcome.Ok -> return result
                is Outcome.Err -> lastError = result.error
            }
        }
        return Outcome.Err(
            lastError
                ?: TranslationError.InvalidRequest(request.provider, "no free metadata provider"),
        )
    }

    private suspend fun executeBatch(
        units: List<TranslationUnit>,
        source: LanguageCode?,
        target: LanguageCode,
        provider: ProviderId,
        prompt: PromptSpec?,
        glossary: List<GlossaryEntry> = emptyList(),
    ): Outcome<BatchTranslationResult> {
        if (units.isEmpty()) {
            return Outcome.Ok(
                BatchTranslationResult(
                    translations = emptyMap(),
                    provider = provider,
                    model = null,
                    promptHash = "",
                    detectedSource = null,
                ),
            )
        }

        val ids = units.map { it.id }
        if (ids.size != ids.toSet().size) {
            return Outcome.Err(TranslationError.InvalidRequest(null, "duplicate translation unit id"))
        }

        val masker = GlossaryMasker(glossary)
        val maskedUnits = masker.mask(units)
        val blank = maskedUnits
            .filter { it.text.isBlank() }
            .associate { it.id to it.text }
        val toTranslate = maskedUnits.filter { it.text.isNotBlank() }

        var resolvedSource = source
        var detected: LanguageCode? = null
        if (toTranslate.isNotEmpty() && resolvedSource == null) {
            val detectSample = toTranslate.firstOrNull { unit -> unit.text.any(Char::isLetter) }
                ?: toTranslate.first()
            when (val result = detectLanguage(detectSample.text)) {
                is Outcome.Ok -> {
                    resolvedSource = result.value
                    detected = result.value
                }

                is Outcome.Err -> {
                    // Detection being unavailable is not fatal; the provider may auto-detect.
                    // InvalidRequest also covers a detect provider that is not configured.
                    if (
                        result.error !is TranslationError.InvalidResponse &&
                        result.error !is TranslationError.InvalidRequest
                    ) {
                        return Outcome.Err(result.error)
                    }
                }
            }
        }

        if (toTranslate.isEmpty()) {
            return Outcome.Ok(
                BatchTranslationResult(
                    translations = blank,
                    provider = provider,
                    model = null,
                    promptHash = "",
                    detectedSource = detected,
                ),
            )
        }

        val translator = providers[provider]
            ?: return Outcome.Err(
                TranslationError.InvalidRequest(provider, "provider is not configured"),
            )

        val result = try {
            translator.translate(
                ProviderRequest(
                    units = toTranslate,
                    source = resolvedSource,
                    target = target,
                    prompt = if (provider in LLM_PROVIDERS) {
                        masker.promptWithGlossary(prompt)
                    } else {
                        prompt
                    },
                ),
            )
        } catch (e: TranslationFailure) {
            return Outcome.Err(e.error)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return Outcome.Err(TranslationError.Network(translator.id, e.message))
        }

        val expected = toTranslate.map { it.id }.toSet()
        if (result.translations.keys != expected) {
            return Outcome.Err(
                TranslationError.Truncated(translator.id, expected.size, result.translations.size),
            )
        }

        return Outcome.Ok(
            BatchTranslationResult(
                translations = blank + masker.restore(result.translations),
                provider = translator.id,
                model = result.model,
                promptHash = promptHash(translator.id, prompt, resolvedSource, target, masker),
                detectedSource = detected,
            ),
        )
    }

    override suspend fun translateTitle(request: TitleTranslationRequest): Outcome<String> {
        if (request.title.isBlank()) {
            return Outcome.Err(
                TranslationError.InvalidRequest(request.provider, "title is blank"),
            )
        }

        // Titles are metadata: LLM and paid providers are never used, the free
        // chain runs PA first (same rule as translateMetadata).
        val chain = if (request.provider in FREE_PROVIDERS) {
            listOf(request.provider)
        } else {
            FREE_PROVIDER_ORDER
        }

        var lastError: MiruError? = null
        for (providerId in chain) {
            val provider = providers[providerId] ?: continue

            val masker = GlossaryMasker(request.glossary)
            val result = try {
                provider.translate(
                    ProviderRequest(
                        units = masker.mask(listOf(TranslationUnit("title", request.title))),
                        source = request.source,
                        target = request.target,
                        prompt = request.prompt,
                    ),
                )
            } catch (e: TranslationFailure) {
                lastError = e.error
                continue
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = TranslationError.Network(provider.id, e.message)
                continue
            }

            val translated = masker.restore(result.translations)["title"]
            if (!translated.isNullOrBlank() && translated != request.title) {
                return Outcome.Ok(translated)
            }
            lastError = TranslationError.InvalidResponse(
                provider.id,
                if (translated.isNullOrBlank()) {
                    "empty title translation"
                } else {
                    "title translation is identical to the original"
                },
            )
        }

        return Outcome.Err(
            lastError ?: TranslationError.InvalidRequest(request.provider, "no title provider configured"),
        )
    }

    override suspend fun detectLanguage(text: String): Outcome<LanguageCode> {
        val provider = providers[detectProvider]
            ?: return Outcome.Err(
                TranslationError.InvalidRequest(detectProvider, "detect provider is not configured"),
            )

        val detected = try {
            provider.detect(text)
        } catch (e: TranslationFailure) {
            return Outcome.Err(e.error)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return Outcome.Err(TranslationError.Network(provider.id, e.message))
        }

        return detected?.let { Outcome.Ok(it) }
            ?: Outcome.Err(
                TranslationError.InvalidResponse(provider.id, "language detection failed"),
            )
    }

    private fun promptHash(
        provider: ProviderId,
        prompt: PromptSpec?,
        source: LanguageCode?,
        target: LanguageCode,
        masker: GlossaryMasker,
    ): String = if (provider in LLM_PROVIDERS) {
        val rendered = renderPrompt(prompt, source, target)
        val path = if (provider == ProviderId.OPENAI_COMPATIBLE) {
            effectiveConfigs
                .firstOrNull { it.provider == ProviderId.OPENAI_COMPATIBLE }
                ?.responsePath?.trim().orEmpty()
        } else {
            ""
        }
        // A custom response path changes what a response means, so it joins
        // the cache identity; blank keeps the historical hash.
        val glossaryId = masker.identity()
        when {
            path.isEmpty() && glossaryId.isEmpty() -> stableHash(rendered)
            else -> stableHash(rendered + "\u0000" + path + "\u0000" + glossaryId)
        }
    } else if (masker.isEmpty) {
        ""
    } else {
        stableHash(masker.identity())
    }
}

private val LLM_PROVIDERS = setOf(
    ProviderId.GEMINI,
    ProviderId.OPENAI,
    ProviderId.OPENAI_COMPATIBLE,
    ProviderId.ANTHROPIC,
)

/** Free backends — the only ones metadata may use. */
private val FREE_PROVIDERS = setOf(
    ProviderId.GOOGLE_PA,
    ProviderId.GOOGLE_FREE,
    ProviderId.YANDEX_PA,
    ProviderId.YANDEX_FREE,
)

/** Fallback order when the selected provider is LLM or paid. */
private val FREE_PROVIDER_ORDER = listOf(
    ProviderId.GOOGLE_PA,
    ProviderId.GOOGLE_FREE,
    ProviderId.YANDEX_PA,
    ProviderId.YANDEX_FREE,
)
