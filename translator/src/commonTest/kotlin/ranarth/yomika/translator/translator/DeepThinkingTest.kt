package ranarth.yomika.translator

import ranarth.yomika.core.api.Outcome
import ranarth.yomika.translator.internal.normalizedEffort
import ranarth.yomika.translator.internal.parseExtraBody
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class DeepThinkingTest {

    @Test
    fun effortNormalization() {
        assertEquals("high", normalizedEffort(" High "))
        assertNull(normalizedEffort(""))
        assertNull(normalizedEffort("turbo"))
        assertNull(normalizedEffort(null))
    }

    @Test
    fun extraBodyParsing() {
        assertEquals(
            "0.3",
            parseExtraBody("""{"temperature":0.3}""")?.get("temperature")?.jsonPrimitive?.content,
        )
        assertNull(parseExtraBody(""))
        assertNull(parseExtraBody("not json"))
        assertNull(parseExtraBody("[1,2]"))
    }

    @Test
    fun compatibleBodyMergesTuningAndEffort() = runTest {
        withContext(Dispatchers.Default) { compatibleBody() }
    }

    private suspend fun compatibleBody() {
        var sentBody = ""
        val engine = MockEngine { request ->
            sentBody = (request.body as TextContent).text
            respond(
                content = """{"choices":[{"message":{"content":"{\"translations\":[{\"id\":\"a\",\"text\":\"Hola\"}]}"}}]}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val manager = TranslationManagerImpl(
            client = HttpClient(engine),
            configs = listOf(
                TranslationProviderConfig(
                    provider = ProviderId.OPENAI_COMPATIBLE,
                    apiKeys = listOf("key"),
                    model = "local-model",
                    baseUrl = "https://llm.test/v1",
                    maxAttempts = 1,
                    reasoningEffort = "medium",
                    extraBodyJson = """{"temperature":0.3,"model":"evil","max_tokens":99}""",
                ),
            ),
        )
        val outcome = manager.translateBatch(
            BatchTranslationRequest(
                bookId = 1,
                chapterKey = "chapter-1",
                units = listOf(TranslationUnit("a", "Hello")),
                source = LanguageCode.parse("en"),
                target = LanguageCode.parse("es"),
                provider = ProviderId.OPENAI_COMPATIBLE,
            ),
        )
        if (outcome is Outcome.Err) fail("expected Ok, got ${outcome.error}")
        val body = Json.parseToJsonElement(sentBody).jsonObject
        assertEquals("medium", body["reasoning_effort"]?.jsonPrimitive?.content)
        assertEquals("0.3", body["temperature"]?.jsonPrimitive?.content)
        // Tuning must not override the configured model; max_tokens may be tuned.
        assertEquals("local-model", body["model"]?.jsonPrimitive?.content)
        assertEquals("99", body["max_tokens"]?.jsonPrimitive?.content)
    }

    // --- Fallback chain + Translation Tuning for the other LLM providers.
    // The primary model answers HTTP 500 (maxAttempts = 1, so no retry);
    // the fallback must produce the translation with tuning merged and the
    // protected fields intact.

    private suspend fun runCaptured(
        config: TranslationProviderConfig,
        successBody: String,
        isPrimary: (url: String, body: JsonObject) -> Boolean,
    ): Pair<BatchTranslationResult, List<Pair<String, JsonObject>>> {
        val captured = mutableListOf<Pair<String, JsonObject>>()
        val engine = MockEngine { request ->
            val body = Json.parseToJsonElement(
                (request.body as TextContent).text,
            ).jsonObject
            captured += request.url.toString() to body
            if (isPrimary(request.url.toString(), body)) {
                respond(
                    content = "boom",
                    status = HttpStatusCode.InternalServerError,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                respond(
                    content = successBody,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val manager = TranslationManagerImpl(
            client = HttpClient(engine),
            configs = listOf(config),
        )
        val outcome = manager.translateBatch(
            BatchTranslationRequest(
                bookId = 1,
                chapterKey = "chapter-1",
                units = listOf(TranslationUnit("a", "Hello")),
                source = LanguageCode.parse("en"),
                target = LanguageCode.parse("es"),
                provider = config.provider,
            ),
        )
        val result = (outcome as? Outcome.Ok)?.value
            ?: fail("expected Ok, got ${(outcome as Outcome.Err).error}")
        assertEquals("Hola", result.translations["a"])
        return result to captured
    }

    @Test
    fun geminiFallbackAndGenerationConfigTuning() = runTest {
        withContext(Dispatchers.Default) {
            val (result, captured) = runCaptured(
                config = TranslationProviderConfig(
                    provider = ProviderId.GEMINI,
                    apiKeys = listOf("key"),
                    model = "gemini-3-main",
                    baseUrl = "https://gemini.test",
                    maxAttempts = 1,
                    reasoningEffort = "high",
                    extraBodyJson = """{"temperature":0.3,"maxOutputTokens":99,""" +
                        """"responseMimeType":"text/plain","responseSchema":{"type":"STRING"}}""",
                    fallbackModels = listOf("gemini-2.5-backup"),
                ),
                successBody = """{"candidates":[{"content":{"parts":[{"text":""" +
                    """"{\"translations\":[{\"id\":\"a\",\"text\":\"Hola\"}]}"}]}}]}""",
                isPrimary = { url, _ -> url.contains("gemini-3-main") },
            )
            assertEquals("gemini-2.5-backup", result.model)
            assertEquals(2, captured.size)
            // Primary (Gemini 3) got thinkingLevel; the 2.5 fallback gets a
            // token budget instead, keyed to the model actually running.
            val primaryGen = captured[0].second.getValue("generationConfig").jsonObject
            assertEquals(
                "high",
                primaryGen.getValue("thinkingConfig").jsonObject
                    .getValue("thinkingLevel").jsonPrimitive.content,
            )
            val (fallbackUrl, fallbackBody) = captured[1]
            assertEquals(
                "https://gemini.test/v1beta/models/gemini-2.5-backup:generateContent",
                fallbackUrl,
            )
            val gen = fallbackBody.getValue("generationConfig").jsonObject
            assertEquals("0.3", gen.getValue("temperature").jsonPrimitive.content)
            assertEquals("99", gen.getValue("maxOutputTokens").jsonPrimitive.content)
            // Protected: tuning cannot replace the structured-output contract.
            assertEquals(
                "application/json",
                gen.getValue("responseMimeType").jsonPrimitive.content,
            )
            assertEquals(
                "OBJECT",
                gen.getValue("responseSchema").jsonObject
                    .getValue("type").jsonPrimitive.content,
            )
            val thinking = gen.getValue("thinkingConfig").jsonObject
            assertEquals("8192", thinking.getValue("thinkingBudget").jsonPrimitive.content)
            assertNull(thinking["thinkingLevel"])
        }
    }

    @Test
    fun openAiFallbackAndTuning() = runTest {
        withContext(Dispatchers.Default) {
            val (result, captured) = runCaptured(
                config = TranslationProviderConfig(
                    provider = ProviderId.OPENAI,
                    apiKeys = listOf("key"),
                    model = "gpt-main",
                    baseUrl = "https://openai.test",
                    maxAttempts = 1,
                    reasoningEffort = "medium",
                    extraBodyJson = """{"temperature":0.3,"max_output_tokens":99,""" +
                        """"reasoning":{"effort":"low"},"model":"evil",""" +
                        """"instructions":"evil","input":"evil",""" +
                        """"text":{"format":{"type":"text"}}}""",
                    fallbackModels = listOf("gpt-backup"),
                ),
                successBody = """{"output_text":""" +
                    """"{\"translations\":[{\"id\":\"a\",\"text\":\"Hola\"}]}"}""",
                isPrimary = { _, body ->
                    body["model"]?.jsonPrimitive?.content == "gpt-main"
                },
            )
            assertEquals("gpt-backup", result.model)
            assertEquals(2, captured.size)
            val body = captured[1].second
            assertEquals("gpt-backup", body.getValue("model").jsonPrimitive.content)
            assertEquals("0.3", body.getValue("temperature").jsonPrimitive.content)
            assertEquals("99", body.getValue("max_output_tokens").jsonPrimitive.content)
            // Tuned reasoning wins over Deep Thinking, like the compatible
            // provider's reasoning_effort.
            assertEquals(
                "low",
                body.getValue("reasoning").jsonObject
                    .getValue("effort").jsonPrimitive.content,
            )
            // Protected: prompt, input and structured-output format stay ours.
            assertTrue(body.getValue("instructions").jsonPrimitive.content != "evil")
            assertTrue(body.getValue("input").jsonPrimitive.content.contains("Hello"))
            assertEquals(
                "json_schema",
                body.getValue("text").jsonObject.getValue("format").jsonObject
                    .getValue("type").jsonPrimitive.content,
            )
        }
    }

    @Test
    fun anthropicFallbackTuningAndMaxTokensClamp() = runTest {
        withContext(Dispatchers.Default) {
            val (result, captured) = runCaptured(
                config = TranslationProviderConfig(
                    provider = ProviderId.ANTHROPIC,
                    apiKeys = listOf("key"),
                    model = "claude-main",
                    baseUrl = "https://anthropic.test",
                    maxAttempts = 1,
                    reasoningEffort = "high",
                    extraBodyJson = """{"temperature":0.3,"max_tokens":10,""" +
                        """"model":"evil","system":"evil","messages":[],""" +
                        """"output_config":{"format":{"type":"text"}}}""",
                    fallbackModels = listOf("claude-backup"),
                ),
                successBody = """{"content":[{"type":"text","text":""" +
                    """"{\"translations\":[{\"id\":\"a\",\"text\":\"Hola\"}]}"}],""" +
                    """"stop_reason":"end_turn"}""",
                isPrimary = { _, body ->
                    body["model"]?.jsonPrimitive?.content == "claude-main"
                },
            )
            assertEquals("claude-backup", result.model)
            assertEquals(2, captured.size)
            val body = captured[1].second
            assertEquals("claude-backup", body.getValue("model").jsonPrimitive.content)
            assertEquals("0.3", body.getValue("temperature").jsonPrimitive.content)
            // Tuned max_tokens=10 is clamped to budget (8192) + 4096.
            assertEquals("12288", body.getValue("max_tokens").jsonPrimitive.content)
            val thinking = body.getValue("thinking").jsonObject
            assertEquals("enabled", thinking.getValue("type").jsonPrimitive.content)
            assertEquals("8192", thinking.getValue("budget_tokens").jsonPrimitive.content)
            // Protected: system prompt, messages and output format stay ours.
            assertTrue(body.getValue("system").jsonPrimitive.content != "evil")
            val messages = body.getValue("messages").jsonArray
            assertEquals(1, messages.size)
            assertTrue(
                messages.single().jsonObject.getValue("content")
                    .jsonPrimitive.content.contains("Hello"),
            )
            assertEquals(
                "json_schema",
                body.getValue("output_config").jsonObject.getValue("format").jsonObject
                    .getValue("type").jsonPrimitive.content,
            )
        }
    }

    @Test
    fun anthropicTunedThinkingBudgetAlsoClampsMaxTokens() = runTest {
        withContext(Dispatchers.Default) {
            val (_, captured) = runCaptured(
                config = TranslationProviderConfig(
                    provider = ProviderId.ANTHROPIC,
                    apiKeys = listOf("key"),
                    model = "claude-main",
                    baseUrl = "https://anthropic.test",
                    maxAttempts = 1,
                    reasoningEffort = "medium",
                    extraBodyJson = """{"max_tokens":100,"thinking":""" +
                        """{"type":"enabled","budget_tokens":20000}}""",
                ),
                successBody = """{"content":[{"type":"text","text":""" +
                    """"{\"translations\":[{\"id\":\"a\",\"text\":\"Hola\"}]}"}],""" +
                    """"stop_reason":"end_turn"}""",
                isPrimary = { _, _ -> false },
            )
            val body = captured.single().second
            // Tuned thinking wins over Deep Thinking and drives the clamp:
            // max_tokens >= 20000 + 4096 even though the effort budget is 4096.
            assertEquals(
                "20000",
                body.getValue("thinking").jsonObject
                    .getValue("budget_tokens").jsonPrimitive.content,
            )
            assertEquals("24096", body.getValue("max_tokens").jsonPrimitive.content)
        }
    }
}
