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
import ranarth.yomika.translator.internal.parseTranslations
import ranarth.yomika.translator.internal.renderPrompt
import ranarth.yomika.translator.internal.splitToBudget
import ranarth.yomika.translator.internal.withProviderTimeout
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeSource

internal class OpenAiProvider(
    private val http: TranslationHttpClient,
    config: TranslationProviderConfig,
    timeSource: TimeSource,
) : TranslationProvider {
    override val id: ProviderId = ProviderId.OPENAI

    private val model = config.model?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL
    private val endpoint = (config.baseUrl?.trimEnd('/') ?: BASE_URL) + "/v1/responses"
    private val timeout = config.timeout
    private val maxOutputTokens = config.maxOutputTokens?.takeIf { it > 0 } ?: DEFAULT_MAX_OUTPUT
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
            maxOutputTokens = maxOutputTokens,
            defaultMaxOutputTokens = DEFAULT_MAX_OUTPUT,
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
                        HttpHeaders.Authorization to "Bearer ${key.orEmpty()}",
                    ),
                )
            }
        },
        logContext = TranslationLogContext(group.size, group.sumOf { it.text.length }),
        parse = { response ->
            parseTranslations(parseOpenAi(response.bodyAsText(), group.size), group, id)
        },
    )

    private fun body(model: String, prompt: String, input: String): String = buildJsonObject {
        // Translation Tuning first: extraBody may tune sampling etc., but
        // model/instructions/input/text below always win so the prompt and
        // the structured-output contract cannot be tuned away. Defaults
        // only fill fields the tuning left unset, like the
        // OpenAI-compatible provider.
        extraBody?.forEach { (key, value) -> put(key, value) }
        if (extraBody?.containsKey("max_output_tokens") != true) {
            put("max_output_tokens", maxOutputTokens)
        }
        if (reasoningEffort != null && extraBody?.containsKey("reasoning") != true) {
            putJsonObject("reasoning") { put("effort", reasoningEffort) }
        }
        put("model", model)
        put("instructions", prompt)
        put("input", input)
        putJsonObject("text") {
            putJsonObject("format") {
                put("type", "json_schema")
                put("name", "translations")
                put("strict", true)
                put("schema", responseSchema)
            }
        }
    }.toString()

    private fun parseOpenAi(body: String, expected: Int): String {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw TranslationFailure(
                TranslationError.InvalidResponse(id, "unexpected OpenAI response"),
            )

        if (root["status"]?.jsonPrimitive?.contentOrNull == "failed") {
            val error = root["error"] as? JsonObject
            val message = error?.get("message")?.jsonPrimitive?.contentOrNull
                ?: error?.get("code")?.jsonPrimitive?.contentOrNull
                ?: "OpenAI response failed"
            throw TranslationFailure(TranslationError.InvalidResponse(id, message))
        }

        val incompleteReason = root["incomplete_details"]
            ?.jsonObject?.get("reason")
            ?.jsonPrimitive?.contentOrNull
        when (incompleteReason) {
            "content_filter" -> throw TranslationFailure(
                TranslationError.ContentBlocked(id, incompleteReason),
            )
            "max_output_tokens" -> throw TranslationFailure(
                TranslationError.Truncated(id, expected, 0),
            )
        }

        val output = root["output"]?.jsonArray
        val outputText = buildString {
            if (output == null) return@buildString
            for (item in output) {
                val content = (item as? JsonObject)?.get("content") as? JsonArray ?: continue
                for (part in content) {
                    val obj = part as? JsonObject ?: continue
                    when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                        "refusal" -> throw TranslationFailure(
                            TranslationError.ContentBlocked(id, "refusal"),
                        )
                        "output_text" -> append(
                            obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        )
                    }
                }
            }
        }.trim()

        root["output_text"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }

        return outputText.takeIf { it.isNotBlank() }
            ?: throw TranslationFailure(
                TranslationError.InvalidResponse(id, "OpenAI returned empty text"),
            )
    }

    private companion object {
        const val BASE_URL = "https://api.openai.com"
        const val DEFAULT_MODEL = "gpt-4o-mini"
        const val DEFAULT_MAX_OUTPUT = 16_384

        val responseSchema: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("translations") {
                    put("type", "array")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("id") { put("type", "string") }
                            putJsonObject("text") { put("type", "string") }
                        }
                        putJsonArray("required") {
                            add(JsonPrimitive("id"))
                            add(JsonPrimitive("text"))
                        }
                        put("additionalProperties", false)
                    }
                }
            }
            putJsonArray("required") {
                add(JsonPrimitive("translations"))
            }
            put("additionalProperties", false)
        }
    }
}
