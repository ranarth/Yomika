package ranarth.yomika.translator

import ranarth.yomika.core.api.Outcome
import ranarth.yomika.translator.internal.GlossaryMasker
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
import kotlin.test.assertTrue

class GlossaryTest {

    @Test
    fun maskRestoreKeepsTitleAndReplacement() {
        val masker = GlossaryMasker(
            listOf(
                GlossaryEntry("Recruitment for the Royal Guard"),
                GlossaryEntry("Royal Guard"),
                GlossaryEntry("sensei", "guru"),
            ),
        )
        val masked = masker.mask(
            listOf(TranslationUnit("a", "Recruitment for the Royal Guard, sensei!")),
        )
        // Longest term wins; the title never reaches the provider.
        assertTrue("Recruitment" !in masked[0].text)
        assertTrue("sensei" !in masked[0].text)
        val restored = masker.restore(mapOf("a" to masked[0].text.lowercase()))
        assertEquals("Recruitment for the Royal Guard, guru!", restored["a"])
    }

    @Test
    fun caseSensitiveTermOnlyMasksExactCase() {
        val masker = GlossaryMasker(
            listOf(GlossaryEntry("Mana", caseSensitive = true)),
        )
        val masked = masker.mask(listOf(TranslationUnit("a", "Mana and mana")))
        assertTrue("Mana" !in masked[0].text)
        assertTrue("mana" in masked[0].text)
        val restored = masker.restore(mapOf("a" to masked[0].text))
        assertEquals("Mana and mana", restored["a"])
    }

    @Test
    fun emptyGlossaryIsIdentity() {
        val masker = GlossaryMasker(emptyList())
        val units = listOf(TranslationUnit("a", "Hello"))
        assertEquals(units, masker.mask(units))
        assertEquals("", masker.identity())
    }

    @Test
    fun batchRestoresGlossaryThroughProvider() = runTest {
        withContext(Dispatchers.Default) { batchBody() }
    }

    private suspend fun batchBody() {
        var requestBody = ""
        val engine = MockEngine { request ->
            requestBody = (request.body as? io.ktor.http.content.TextContent)?.text.orEmpty()
            respond(
                content = """{"choices":[{"message":{"content":"{\"translations\":[{\"id\":\"a\",\"text\":\"ZXQGL0QXZ datang\"}]}"}}]}""",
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
                ),
            ),
        )
        val outcome = manager.translateBatch(
            BatchTranslationRequest(
                bookId = 1,
                chapterKey = "chapter-1",
                units = listOf(TranslationUnit("a", "Sakura Hime arrives")),
                source = LanguageCode.parse("en"),
                target = LanguageCode.parse("id"),
                provider = ProviderId.OPENAI_COMPATIBLE,
                glossary = listOf(GlossaryEntry("Sakura Hime")),
            ),
        )
        val result = (outcome as Outcome.Ok).value
        assertEquals("Sakura Hime datang", result.translations["a"])
        // Prompt names the placeholder; masked unit text hides the term.
        assertTrue("ZXQGL0QXZ" in requestBody)
        assertTrue("Glossary:" in requestBody)
    }
}
