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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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
}
