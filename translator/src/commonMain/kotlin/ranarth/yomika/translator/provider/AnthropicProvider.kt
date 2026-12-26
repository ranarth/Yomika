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
import ranarth.yomika.translator.internal.normalizedEffort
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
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
    private val keys = KeyRotator(config.apiKeys, timeSource = timeSource)
    private val executor = KeyedHttpExecutor(
        keys, id, config.maxAttempts,
        eventListener = config.eventListener, logModel = model, logHost = hostOf(endpoint),
    )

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
        for (parsed in results) {
            translations.putAll(parsed)
        }

        return ProviderResult(plan.restore(translations), model)
    }

    private suspend fun translateGroup(
        group: List<TranslationUnit>,
        prompt: String,
    ): Map<String, String> = executor.execute(
        request = { key ->
            withProviderTimeout(id, timeout) {
                http.post(
                    url = endpoint,
                    body = body(prompt, jsonInput(group)),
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

    private fun body(prompt: String, input: String): String = buildJsonObject {
        put("model", model)
        // Extended thinking counts toward max_tokens; keep room for the answer.
        val budget = reasoningEffort?.let(::thinkingBudget)
        put("max_tokens", if (budget == null) maxTokens else maxOf(maxTokens, budget + 4_096))
        budget?.let {
            putJsonObject("thinking") {
                put("type", "enabled")
                put("budget_tokens", it)
            }
        }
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
