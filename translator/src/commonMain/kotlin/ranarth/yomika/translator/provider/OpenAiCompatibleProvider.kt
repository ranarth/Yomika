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
import ranarth.yomika.translator.internal.extractResponsePathTranslations
import ranarth.yomika.translator.internal.hostOf
import ranarth.yomika.translator.internal.LLM_UNIT_OVERHEAD
import ranarth.yomika.translator.internal.ProviderRequest
import ranarth.yomika.translator.internal.ProviderResult
import ranarth.yomika.translator.internal.TranslationProvider
import ranarth.yomika.translator.internal.boundedMap
import ranarth.yomika.translator.internal.chunkUnitGroups
import ranarth.yomika.translator.internal.jsonInput
import ranarth.yomika.translator.internal.llmMaxChars
import ranarth.yomika.translator.internal.fallbackCooldown
import ranarth.yomika.translator.internal.modelChain
import ranarth.yomika.translator.internal.normalizedEffort
import ranarth.yomika.translator.internal.orderByCooldown
import ranarth.yomika.translator.internal.shouldFallback
import ranarth.yomika.translator.internal.parseExtraBody
import ranarth.yomika.translator.internal.parseTranslations
import ranarth.yomika.translator.internal.renderPrompt
import ranarth.yomika.translator.internal.splitToBudget
import ranarth.yomika.translator.internal.translationsJsonSchema
import ranarth.yomika.translator.internal.withProviderTimeout
import ranarth.yomika.translator.openAiCompatibleChatEndpoint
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Any OpenAI chat-completions compatible endpoint (OpenRouter, Ollama, LM Studio...). */
internal class OpenAiCompatibleProvider(
    private val http: TranslationHttpClient,
    config: TranslationProviderConfig,
    timeSource: TimeSource,
) : TranslationProvider {
    override val id: ProviderId = ProviderId.OPENAI_COMPATIBLE

    private val model = config.model?.takeIf { it.isNotBlank() }
    private val endpoint = config.baseUrl?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let(::openAiCompatibleChatEndpoint)
    private val timeout = config.timeout
    private val maxOutputTokens = config.maxOutputTokens?.takeIf { it > 0 } ?: DEFAULT_MAX_OUTPUT
    private val maxCharsPerRequest = config.maxCharsPerRequest
    private val useJsonSchema = config.useJsonSchema
    private val responsePath = config.responsePath?.trim().orEmpty()
    private val reasoningEffort = normalizedEffort(config.reasoningEffort)
    private val extraBody = parseExtraBody(config.extraBodyJson)
    private val concurrency = config.chunkConcurrency.coerceIn(1, 32)
    private val keys = KeyRotator(config.apiKeys, timeSource = timeSource)
    private val maxAttempts = config.maxAttempts
    private val eventListener = config.eventListener
    private val logHost = hostOf(endpoint)
    private val fallbackModels = config.fallbackModels
    private val timeSource = timeSource

    // One executor per model so translation logs name the model that
    // actually ran; they all share the same key rotation.
    private val executors = mutableMapOf<String, KeyedHttpExecutor>()
    private val executorsMutex = Mutex()

    private suspend fun executorFor(model: String): KeyedHttpExecutor =
        executorsMutex.withLock {
            executors.getOrPut(model) {
                KeyedHttpExecutor(
                    keys, id, maxAttempts,
                    eventListener = eventListener, logModel = model, logHost = logHost,
                )
            }
        }

    // MiruProxy cooldown: a model that just failed goes to the back of the
    // queue for the next groups instead of being retried first every time.
    private val cooldownMutex = Mutex()
    private val coolingUntil = mutableMapOf<String, TimeMark>()

    private suspend fun orderedChain(primary: String): List<String> {
        val chain = modelChain(primary, fallbackModels)
        if (chain.size == 1) return chain
        val cooling = cooldownMutex.withLock {
            coolingUntil.entries.removeAll { it.value.hasPassedNow() }
            coolingUntil.keys.toSet()
        }
        return orderByCooldown(chain, cooling)
    }

    private suspend fun coolDown(model: String, error: TranslationError) {
        cooldownMutex.withLock {
            coolingUntil[model] = timeSource.markNow() + fallbackCooldown(error)
        }
    }

    override suspend fun translate(request: ProviderRequest): ProviderResult {
        val resolvedModel = model ?: throw TranslationFailure(
            TranslationError.InvalidRequest(id, "model is required"),
        )
        val url = endpoint ?: throw TranslationFailure(
            TranslationError.InvalidRequest(id, "baseUrl is required"),
        )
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
            groups.map { group -> translateGroup(group, prompt, resolvedModel, url) }
        } else {
            boundedMap(groups, concurrency) { group ->
                translateGroup(group, prompt, resolvedModel, url)
            }
        }
        val translations = linkedMapOf<String, String>()
        for ((parsed, _) in results) {
            translations.putAll(parsed)
        }
        // Name every model that contributed, primary first.
        val usedModels = results.map { it.second }.distinct()
            .sortedBy { if (it == resolvedModel) 0 else 1 }

        return ProviderResult(plan.restore(translations), usedModels.joinToString(", "))
    }

    /**
     * One group through the model chain: primary first, then each fallback
     * in order until one succeeds. Returns the translations and the model
     * that produced them. The last failure is rethrown when all fail.
     */
    private suspend fun translateGroup(
        group: List<TranslationUnit>,
        prompt: String,
        primary: String,
        url: String,
    ): Pair<Map<String, String>, String> {
        val chain = orderedChain(primary)
        var lastFailure: TranslationFailure? = null
        for ((index, model) in chain.withIndex()) {
            try {
                return translateGroupWithModel(group, prompt, model, url) to model
            } catch (e: CancellationException) {
                throw e
            } catch (e: TranslationFailure) {
                if (e.preflight || !shouldFallback(e.error) || index == chain.lastIndex) {
                    throw e
                }
                coolDown(model, e.error)
                lastFailure = e
            }
        }
        throw lastFailure ?: TranslationFailure(
            TranslationError.InvalidRequest(id, "model is required"),
        )
    }

    private suspend fun translateGroupWithModel(
        group: List<TranslationUnit>,
        prompt: String,
        model: String,
        url: String,
    ): Map<String, String> = executorFor(model).execute(
        request = { key ->
            withProviderTimeout(id, timeout) {
                http.post(
                    url = url,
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
            val body = response.bodyAsText()
            if (responsePath.isBlank()) {
                parseTranslations(parseContent(body, group.size), group, id)
            } else {
                checkFinishReason(body, group.size)
                extractResponsePathTranslations(body, responsePath, group, id)
            }
        },
    )

    private fun body(model: String, prompt: String, input: String): String = buildJsonObject {
        // Translation Tuning first: extraBody may tune sampling etc., but
        // model/messages/response_format below always win.
        extraBody?.forEach { (key, value) -> put(key, value) }
        if (reasoningEffort != null && extraBody?.containsKey("reasoning_effort") != true) {
            put("reasoning_effort", reasoningEffort)
        }
        put("model", model)
        putJsonArray("messages") {
            add(
                buildJsonObject {
                    put("role", "system")
                    put("content", prompt)
                },
            )
            add(
                buildJsonObject {
                    put("role", "user")
                    put("content", input)
                },
            )
        }
        if (extraBody?.containsKey("max_tokens") != true) put("max_tokens", maxOutputTokens)
        putJsonObject("response_format") {
            if (useJsonSchema) {
                put("type", "json_schema")
                putJsonObject("json_schema") {
                    put("name", "translations")
                    put("strict", true)
                    put("schema", translationsJsonSchema)
                }
            } else {
                put("type", "json_object")
            }
        }
    }.toString()

    /** Truncation / content-filter signals, when the server sends choices. */
    private fun checkFinishReason(body: String, expected: Int) {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return
        val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject ?: return
        checkFinishReason(choice, expected)
    }

    private fun checkFinishReason(choice: JsonObject, expected: Int) {
        when (choice["finish_reason"]?.jsonPrimitive?.contentOrNull) {
            "length" -> throw TranslationFailure(
                TranslationError.Truncated(id, expected, 0),
            )
            "content_filter" -> throw TranslationFailure(
                TranslationError.ContentBlocked(id, "content_filter"),
            )
        }
    }

    private fun parseContent(body: String, expected: Int): String {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw TranslationFailure(
                TranslationError.InvalidResponse(id, "unexpected OpenAI-compatible response"),
            )

        val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw TranslationFailure(
                TranslationError.InvalidResponse(id, "OpenAI-compatible response has no choices"),
            )

        checkFinishReason(choice, expected)

        val messageText = when (val content = choice["message"]?.jsonObject?.get("content")) {
            is JsonPrimitive -> content.contentOrNull
            is JsonArray -> content.mapNotNull { part ->
                val obj = part as? JsonObject ?: return@mapNotNull null
                when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                    "text", "output_text", null -> obj["text"]?.jsonPrimitive?.contentOrNull
                    else -> null
                }
            }.joinToString("")
            else -> null
        }
        // Older/legacy-compatible servers answer with choices[0].text instead
        // of a message object; keep that as the fallback.
        val text = (messageText ?: choice["text"]?.jsonPrimitive?.contentOrNull)?.trim()

        return text?.takeIf { it.isNotBlank() }
            ?: throw TranslationFailure(
                TranslationError.InvalidResponse(id, "OpenAI-compatible returned empty text"),
            )
    }

    private companion object {
        const val DEFAULT_MAX_OUTPUT = 4_096
    }
}
