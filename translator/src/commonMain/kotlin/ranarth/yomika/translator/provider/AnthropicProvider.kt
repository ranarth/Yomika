package ranarth.yomika.translator.provider

import ranarth.yomika.translator.ProviderId
import ranarth.yomika.translator.TranslationError
import ranarth.yomika.translator.TranslationFailure
import ranarth.yomika.translator.TranslationHttpClient
import ranarth.yomika.translator.TranslationProviderConfig
import ranarth.yomika.translator.TranslationUnit
import ranarth.yomika.translator.internal.KeyRotator
import ranarth.yomika.translator.internal.KeyedHttpExecutor
import ranarth.yomika.translator.internal.TranslationLogContext
import ranarth.yomika.translator.internal.hostOf
import ranarth.yomika.translator.internal.LLM_UNIT_OVERHEAD
import ranarth.yomika.translator.internal.ProviderRequest
import ranarth.yomika.translator.internal.ProviderResult
import ranarth.yomika.translator.internal.TranslationProvider
import ranarth.yomika.translator.internal.boundedMap
import ranarth.yomika.translator.internal.chunkUnitGroups
import ranarth.yomika.translator.internal.jsonInput
import ranarth.yomika.translator.internal.llmMaxChars
import ranarth.yomika.translator.internal.FallbackModelChain
import ranarth.yomika.translator.internal.normalizedEffort
import ranarth.yomika.translator.internal.parseExtraBody
import ranarth.yomika.translator.internal.usedModelLabel
import ranarth.yomika.translator.internal.thinkingBudget
import ranarth.yomika.translator.internal.parseTranslations
import ranarth.yomika.translator.internal.renderPrompt
import ranarth.yomika.translator.internal.splitToBudget
import ranarth.yomika.translator.internal.translationsJsonSchema
import ranarth.yomika.translator.internal.withProviderTimeout
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeSource

internal class AnthropicProvider(
    private val http: TranslationHttpClient,
    config: TranslationProviderConfig,
    timeSource: TimeSource,
) : TranslationProvider {
    override val id: ProviderId = ProviderId.ANTHROPIC

    private val model = config.model?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL
    private val endpoint = (config.baseUrl?.trimEnd('/') ?: BASE_URL) + "/v1/messages"
    private val timeout = config.timeout
    private val maxOutputTokens = config.maxOutputTokens
    private val maxTokens = maxOutputTokens?.takeIf { it > 0 } ?: DEFAULT_MAX_TOKENS
    private val maxCharsPerRequest = config.maxCharsPerRequest
    private val concurrency = config.chunkConcurrency.coerceIn(1, 32)
    private val reasoningEffort = normalizedEffort(config.reasoningEffort)
    // Translation Tuning: JSON merged into the request body (see body()).
    private val extraBody = parseExtraBody(config.extraBodyJson)
    private val keys = KeyRotator(config.apiKeys, timeSource = timeSource)
    private val maxAttempts = config.maxAttempts
    private val eventListener = config.eventListener
    private val fallbackChain = FallbackModelChain(id, config.fallbackModels, timeSource)

    // One executor per model so translation logs name the model that
    // actually ran; they all share the same key rotation.
    private val executors = mutableMapOf<String, KeyedHttpExecutor>()
    private val executorsMutex = Mutex()

    private suspend fun executorFor(model: String): KeyedHttpExecutor =
        executorsMutex.withLock {
            executors.getOrPut(model) {
                KeyedHttpExecutor(
                    keys, id, maxAttempts,
                    eventListener = eventListener, logModel = model,
                    logHost = hostOf(endpoint),
                )
            }
        }

    override suspend fun translate(request: ProviderRequest): ProviderResult {
        val prompt = renderPrompt(request.prompt, request.source, request.target)
        val maxChars = llmMaxChars(
            configured = maxCharsPerRequest,
            maxOutputTokens = maxTokens,
            defaultMaxOutputTokens = DEFAULT_MAX_TOKENS,
            target = request.target,
        )
        val plan = splitToBudget(request.units, maxChars, id)
        val groups = chunkUnitGroups(plan.units, maxChars, overheadPerUnit = LLM_UNIT_OVERHEAD)
        val results = if (concurrency == 1) {
            groups.map { group -> translateGroup(group, prompt) }
        } else {
            boundedMap(groups, concurrency) { group -> translateGroup(group, prompt) }
        }
        val translations = linkedMapOf<String, String>()
        for ((parsed, _) in results) {
            translations.putAll(parsed)
        }

        return ProviderResult(
            plan.restore(translations),
            usedModelLabel(model, results.map { it.second }),
        )
    }

    /** One group through the model chain (see [FallbackModelChain]). */
    private suspend fun translateGroup(
        group: List<TranslationUnit>,
        prompt: String,
    ): Pair<Map<String, String>, String> =
        fallbackChain.run(model) { chainModel ->
            translateGroupWithModel(group, prompt, chainModel)
        }

    private suspend fun translateGroupWithModel(
        group: List<TranslationUnit>,
        prompt: String,
        model: String,
    ): Map<String, String> = executorFor(model).execute(
        request = { key ->
            withProviderTimeout(id, timeout) {
                http.post(
                    url = endpoint,
                    body = body(model, prompt, jsonInput(group)),
                    contentType = ContentType.Application.Json.toString(),
                    headers = mapOf(
                        "x-api-key" to key.orEmpty(),
                        "anthropic-version" to ANTHROPIC_VERSION,
                    ),
                )
            }
        },
        logContext = TranslationLogContext(group.size, group.sumOf { it.text.length }),
        parse = { response ->
            parseTranslations(parseContent(response.bodyAsText(), group.size), group, id)
        },
    )

    private fun body(model: String, prompt: String, input: String): String = buildJsonObject {
        // Translation Tuning first: extraBody may tune sampling etc., but
        // model/system/messages/output_config below always win so the
        // prompt and the structured-output contract cannot be tuned away.
        extraBody?.forEach { (key, value) -> put(key, value) }
        // Extended thinking counts toward max_tokens; keep room for the
        // answer. A tuned max_tokens is honored but clamped to at least
        // budget + 4096 (the Deep Thinking budget, or a larger budget the
        // tuning itself asked for); an unusable tuned value falls back to
        // the configured limit instead of failing the request shape.
        val budget = reasoningEffort?.let(::thinkingBudget)
        val tunedBudget = (extraBody?.get("thinking") as? JsonObject)
            ?.get("budget_tokens")?.let { it as? JsonPrimitive }?.intOrNull
        val clampBudget = listOfNotNull(budget, tunedBudget).maxOrNull()
        val tunedMaxTokens = (extraBody?.get("max_tokens") as? JsonPrimitive)
            ?.intOrNull?.takeIf { it > 0 }
        val requestedMaxTokens = tunedMaxTokens ?: maxTokens
        put(
            "max_tokens",
            if (clampBudget == null) {
                requestedMaxTokens
            } else {
                maxOf(requestedMaxTokens, clampBudget + 4_096)
            },
        )
        if (budget != null && extraBody?.containsKey("thinking") != true) {
            putJsonObject("thinking") {
                put("type", "enabled")
                put("budget_tokens", budget)
            }
        }
        put("model", model)
        put("system", prompt)
        putJsonArray("messages") {
            add(
                buildJsonObject {
                    put("role", "user")
                    put("content", input)
                },
            )
        }
        putJsonObject("output_config") {
            putJsonObject("format") {
                put("type", "json_schema")
                put("schema", translationsJsonSchema)
            }
        }
    }.toString()

    private fun parseContent(body: String, expected: Int): String {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw TranslationFailure(
                TranslationError.InvalidResponse(id, "unexpected Anthropic response"),
            )

        when (root["stop_reason"]?.jsonPrimitive?.contentOrNull) {
            "max_tokens", "model_context_window_exceeded" -> throw TranslationFailure(
                TranslationError.Truncated(id, expected, 0),
            )
            "refusal" -> throw TranslationFailure(
                TranslationError.ContentBlocked(id, "refusal"),
            )
        }

        val content = root["content"]?.jsonArray
            ?: throw TranslationFailure(
                TranslationError.InvalidResponse(id, "Anthropic returned no content"),
            )
        val text = buildString {
            for (part in content) {
                val obj = part as? JsonObject ?: continue
                when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                    "text" -> append(obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty())
                    "refusal" -> throw TranslationFailure(
                        TranslationError.ContentBlocked(id, "refusal"),
                    )
                }
            }
        }.trim()

        return text.takeIf { it.isNotBlank() }
            ?: throw TranslationFailure(
                TranslationError.InvalidResponse(id, "Anthropic returned empty text"),
            )
    }

    private companion object {
        const val BASE_URL = "https://api.anthropic.com"
        const val DEFAULT_MODEL = "claude-sonnet-5-5"
        const val DEFAULT_MAX_TOKENS = 65_536
        const val ANTHROPIC_VERSION = "2023-06-01"
    }
}
