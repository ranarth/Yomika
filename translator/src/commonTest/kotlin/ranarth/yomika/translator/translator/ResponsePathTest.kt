package ranarth.yomika.translator

import ranarth.yomika.core.api.Outcome
import ranarth.yomika.translator.internal.extractResponsePathTranslations
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail

class ResponsePathTest {

    private val units = listOf(
        TranslationUnit("a", "Hello"),
        TranslationUnit("b", "World"),
    )

    private fun extract(body: String, path: String, units: List<TranslationUnit> = this.units) =
        extractResponsePathTranslations(body, path, units, ProviderId.OPENAI_COMPATIBLE)

    @Test
    fun nestedPathExtractsLlmAnswer() {
        val body = """{"choices":[{"message":{"content":"{\"translations\":[{\"id\":\"a\",\"text\":\"Hola\"},{\"id\":\"b\",\"text\":\"Mundo\"}]}"}}]}"""
        val result = extract(body, "choices[0].message.content")
        assertEquals("Hola", result["a"])
        assertEquals("Mundo", result["b"])
    }

    @Test
    fun arrayAtPathAlignsByIndex() {
        val result = extract(
            """{"data":{"translations":["Hola","Mundo"]}}""",
            "data.translations",
        )
        assertEquals(mapOf("a" to "Hola", "b" to "Mundo"), result)
    }

    @Test
    fun rootIndexAndWildcardWork() {
        assertEquals(
            mapOf("a" to "Hola", "b" to "Mundo"),
            extract("""[{"text":"Hola"},{"text":"Mundo"}]""", "[*].text"),
        )
        assertEquals(
            mapOf("a" to "Hola"),
            extract("""[{"text":"Hola"}]""", "[0].text", units.take(1)),
        )
    }

    @Test
    fun arrayLengthMismatchIsAnError() {
        assertFailsWith<TranslationFailure> {
            extract("""{"translations":["only one"]}""", "translations")
        }
    }

    @Test
    fun missingPathAndNonStringValuesAreErrors() {
        assertFailsWith<TranslationFailure> {
            extract("""{"choices":[]}""", "choices[0].message.content")
        }
        assertFailsWith<TranslationFailure> {
            extract("""{"code":200}""", "code", units.take(1))
        }
        assertFailsWith<TranslationFailure> {
            extract("""{"text":""}""", "text", units.take(1))
        }
    }

    @Test
    fun singlePlainStringIsTakenAsIs() {
        val result = extract("""{"result":"Hola"}""", "result", units.take(1))
        assertEquals("Hola", result["a"])
    }

    @Test
    fun providerUsesConfiguredResponsePathAndLogsMaskedKey() = runTest {
        withContext(Dispatchers.Default) { providerResponsePathBody() }
    }

    private suspend fun providerResponsePathBody() {
        val events = mutableListOf<TranslationLogEvent>()
        val engine = MockEngine {
            respond(
                content = """{"output":{"texts":["Hola","Mundo"]}}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val manager = TranslationManagerImpl(
            client = HttpClient(engine),
            configs = listOf(
                TranslationProviderConfig(
                    provider = ProviderId.OPENAI_COMPATIBLE,
                    apiKeys = listOf("sk-secret-key-1234"),
                    model = "local-model",
                    baseUrl = "https://llm.test/v1",
                    maxAttempts = 1,
                    responsePath = "output.texts",
                ),
            ),
            eventListener = { events += it },
        )
        val outcome = manager.translateBatch(
            BatchTranslationRequest(
                bookId = 1,
                chapterKey = "chapter-1",
                units = units,
                source = LanguageCode.parse("en"),
                target = LanguageCode.parse("es"),
                provider = ProviderId.OPENAI_COMPATIBLE,
            ),
        )
        val result = when (outcome) {
            is Outcome.Ok -> outcome.value
            is Outcome.Err -> fail("expected Ok, got ${outcome.error}")
        }
        assertEquals("Hola", result.translations["a"])
        assertEquals("Mundo", result.translations["b"])
        val success = events.single { it.outcome == TranslationLogOutcome.SUCCESS }
        assertTrue(success.isFinal)
        assertEquals("local-model", success.model)
        assertEquals("#1 ••••1234", success.keyLabel)
        assertTrue(events.none { it.keyLabel?.contains("secret") == true })
    }

    @Test
    fun promptHashChangesWithResponsePath() = runTest {
        withContext(Dispatchers.Default) { promptHashBody() }
    }

    private suspend fun promptHashBody() {
        suspend fun hashFor(path: String?): String {
            val engine = MockEngine {
                respond(
                    content = """{"choices":[{"message":{"content":"{\"translations\":[{\"id\":\"a\",\"text\":\"Hola\"}]}"},"finish_reason":"stop"}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val manager = TranslationManagerImpl(
                client = HttpClient(engine),
                configs = listOf(
                    TranslationProviderConfig(
                        provider = ProviderId.OPENAI_COMPATIBLE,
                        apiKeys = listOf("test-key"),
                        model = "local-model",
                        baseUrl = "https://llm.test/v1",
                        maxAttempts = 1,
                        responsePath = path,
                    ),
                ),
            )
            val outcome = manager.translateBatch(
                BatchTranslationRequest(
                    bookId = 1,
                    chapterKey = "chapter-1",
                    units = units.take(1),
                    source = LanguageCode.parse("en"),
                    target = LanguageCode.parse("es"),
                    provider = ProviderId.OPENAI_COMPATIBLE,
                ),
            )
            return when (outcome) {
                is Outcome.Ok -> outcome.value.promptHash
                is Outcome.Err -> fail("expected Ok, got ${outcome.error}")
            }
        }
        assertTrue(hashFor(null) != hashFor("choices[0].message.content"))
        assertEquals(hashFor(null), hashFor("  "))
    }
}
