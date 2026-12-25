package ranarth.yomika.translator.provider

import ranarth.yomika.translator.LanguageCode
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
import ranarth.yomika.translator.internal.ProviderRequest
import ranarth.yomika.translator.internal.ProviderResult
import ranarth.yomika.translator.internal.TranslationProvider
import ranarth.yomika.translator.internal.cappedMaxChars
import ranarth.yomika.translator.internal.chunkUnitGroups
import ranarth.yomika.translator.internal.splitToBudget
import ranarth.yomika.translator.internal.withProviderTimeout
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.time.TimeSource

internal class YandexCloudProvider(
    private val http: TranslationHttpClient,
    config: TranslationProviderConfig,
    timeSource: TimeSource,
) : TranslationProvider {
    override val id: ProviderId = ProviderId.YANDEX_CLOUD

    // baseUrl override is used as the full endpoint (handy for proxies and tests).
    private val endpoint = config.baseUrl?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: DEFAULT_ENDPOINT
    private val folderId = config.folderId?.takeIf { it.isNotBlank() }
    private val timeout = config.timeout
    private val maxChars = cappedMaxChars(config.maxCharsPerRequest, MAX_CHARS)
    private val keys = KeyRotator(config.apiKeys, timeSource = timeSource)
    private val executor = KeyedHttpExecutor(
        keys, id, config.maxAttempts,
        eventListener = config.eventListener, logHost = hostOf(endpoint),
    )

    override suspend fun translate(request: ProviderRequest): ProviderResult {
        val plan = splitToBudget(request.units, maxChars, id)
        val translations = mutableMapOf<String, String>()
        var detected: LanguageCode? = null

        for (group in chunkUnitGroups(plan.units, maxChars)) {
            val parsed = executor.execute(
                request = { key ->
                    withProviderTimeout(id, timeout) {
                        http.post(
                            url = endpoint,
                            body = body(group, request),
                            contentType = ContentType.Application.Json.toString(),
                            headers = mapOf(
                                HttpHeaders.Authorization to "Api-Key ${key.orEmpty()}",
                            ),
                        )
                    }
                },
                logContext = TranslationLogContext(group.size, group.sumOf { it.text.length }),
                parse = { response -> parseResponse(response.bodyAsText(), group) },
            )
            translations.putAll(parsed.translations)
            if (detected == null) detected = parsed.detected
        }

        return ProviderResult(plan.restore(translations), model = null, detectedSource = detected)
    }

    private fun body(units: List<TranslationUnit>, request: ProviderRequest): String =
        buildJsonObject {
            putJsonArray("texts") {
                for (unit in units) add(JsonPrimitive(unit.text))
            }
            put("targetLanguageCode", request.target.value)
            request.source?.let { put("sourceLanguageCode", it.value) }
            put("format", "PLAIN_TEXT")
            folderId?.let { put("folderId", it) }
        }.toString()

    private fun parseResponse(body: String, units: List<TranslationUnit>): Parsed {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw TranslationFailure(
                TranslationError.InvalidResponse(id, "unexpected Yandex Cloud response"),
            )
        val items = root["translations"]?.jsonArray
            ?: throw TranslationFailure(
                TranslationError.InvalidResponse(id, "Yandex Cloud returned no translations"),
            )
        if (items.size != units.size) {
            throw TranslationFailure(TranslationError.Truncated(id, units.size, items.size))
        }

        val translations = linkedMapOf<String, String>()
        var detected: LanguageCode? = null
        items.forEachIndexed { index, element ->
            val obj = element as? JsonObject
                ?: throw TranslationFailure(
                    TranslationError.InvalidResponse(id, "Yandex Cloud translation is not an object"),
                )
            val text = obj["text"]?.jsonPrimitive?.contentOrNull
                ?: throw TranslationFailure(
                    TranslationError.InvalidResponse(id, "Yandex Cloud translation without text"),
                )
            translations[units[index].id] = text
            if (detected == null) {
                detected = obj["detectedLanguageCode"]
                    ?.jsonPrimitive?.contentOrNull
                    ?.let { parseLanguage(it) }
            }
        }

        return Parsed(translations, detected)
    }

    private fun parseLanguage(raw: String): LanguageCode? =
        runCatching { LanguageCode.parse(raw) }.getOrNull()

    private data class Parsed(
        val translations: Map<String, String>,
        val detected: LanguageCode?,
    )

    private companion object {
        const val DEFAULT_ENDPOINT =
            "https://translate.api.cloud.yandex.net/translate/v2/translate"
        const val MAX_CHARS = 9_000
    }
}
