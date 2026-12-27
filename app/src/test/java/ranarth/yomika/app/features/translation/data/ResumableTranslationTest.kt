package ranarth.yomika.app.features.translation.data

import ranarth.yomika.app.features.translation.domain.ChapterTranslationResult
import ranarth.yomika.app.features.translation.domain.MetadataRequest
import ranarth.yomika.app.features.translation.domain.MetadataTranslationResult
import ranarth.yomika.app.features.translation.domain.TranslationEngine
import ranarth.yomika.app.features.translation.domain.TranslationRequest
import ranarth.yomika.core.api.Outcome
import ranarth.yomika.translator.LanguageCode
import ranarth.yomika.translator.ProviderId
import ranarth.yomika.translator.TranslationError
import ranarth.yomika.translator.TranslationRevision
import ranarth.yomika.translator.TranslationUnit
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumableTranslationTest {

    /** Translates every unit as "T:<id>", optionally failing one unit once. */
    private class FakeEngine(
        var failUnitId: String? = null,
        var failProvider: ProviderId? = null,
        var omitUnitId: String? = null,
        var omitProvider: ProviderId? = null,
    ) : TranslationEngine {
        val receivedUnitIds = mutableListOf<List<String>>()
        val receivedProviders = mutableListOf<ProviderId>()

        override suspend fun translateChapter(
            request: TranslationRequest,
        ): Outcome<ChapterTranslationResult> {
            receivedUnitIds += request.units.map { it.id }
            receivedProviders += request.provider
            if (request.units.any { it.id == failUnitId } &&
                (failProvider == null || failProvider == request.provider)
            ) {
                failUnitId = null
                return Outcome.Err(
                    TranslationError.Network(request.provider, "boom"),
                )
            }
            val omit = omitUnitId?.takeIf {
                omitProvider == null || omitProvider == request.provider
            }
            if (omit != null && request.units.any { it.id == omit }) {
                omitUnitId = null
            }
            return Outcome.Ok(
                ChapterTranslationResult(
                    translations = request.units
                        .filter { it.id != omit }
                        .associate { it.id.toInt() to "T:${it.id}" },
                    provider = request.provider,
                    model = "fake-model",
                ),
            )
        }

        override suspend fun translateMetadata(
            request: MetadataRequest,
        ): Outcome<MetadataTranslationResult> =
            Outcome.Err(TranslationError.Network(request.provider, "unused"))
    }

    private fun request(units: List<TranslationUnit>) = TranslationRequest(
        bookId = 1,
        bookUrl = "https://example.com/book",
        chapterUrl = "https://example.com/book/1",
        units = units,
        source = LanguageCode.parse("en"),
        target = LanguageCode.parse("id"),
        provider = ProviderId.OPENAI_COMPATIBLE,
        prompt = null,
        revision = TranslationRevision(sourceHash = "src", pipelineVersion = "1"),
    )

    private fun units(count: Int): List<TranslationUnit> =
        (1..count).map { TranslationUnit(it.toString(), "paragraph number $it text") }

    private fun tempStore(
        now: () -> Long = { 1_000_000L },
        ttlMs: Long = PartialTranslationStore.DEFAULT_TTL_MS,
    ): PartialTranslationStore {
        val dir = Files.createTempDirectory("partial-cache-test").toFile()
        return PartialTranslationStore(File(dir, "partial.json"), now, { ttlMs })
    }

    @Test
    fun `four of five chunks survive a failure and retry only translates the last`() =
        runTest {
            val store = tempStore()
            val fake = FakeEngine(failUnitId = "5")
            val engine = ResumableTranslationEngine(
                delegate = fake,
                store = { store },
                chunkChars = { 256 },
                fallbackProvider = { null },
            )
            val longUnits = units(5).map {
                it.copy(text = it.text + " " + "x".repeat(160))
            }
            val request = request(longUnits)

            val first = engine.translateChapter(request)
            assertTrue(first is Outcome.Err)
            // 4 blocks persisted despite the overall failure.
            assertEquals(4, store.loadValid(partialTranslationKey(request), request.units).blocks.size)

            val second = engine.translateChapter(request)
            assertTrue(second is Outcome.Ok)
            val translations = (second as Outcome.Ok).value.translations
            assertEquals((1..5).associateWith { "T:$it" }, translations)
            // The retry sent only the missing block.
            assertEquals(listOf("5"), fake.receivedUnitIds.last())
            // Partial progress is dropped once the chapter completes.
            assertTrue(
                store.loadValid(partialTranslationKey(request), request.units).blocks.isEmpty(),
            )
        }

    @Test
    fun `fallback provider resumes only the unfinished chunks`() = runTest {
        val store = tempStore()
        val fake = FakeEngine(
            failUnitId = "3",
            failProvider = ProviderId.OPENAI_COMPATIBLE,
        )
        val engine = ResumableTranslationEngine(
            delegate = fake,
            store = { store },
            chunkChars = { 256 },
            fallbackProvider = { ProviderId.GOOGLE_FREE },
        )
        val longUnits = units(5).map {
            it.copy(text = it.text + " " + "x".repeat(160))
        }
        val request = request(longUnits)

        val result = engine.translateChapter(request)

        assertTrue(result is Outcome.Ok)
        val value = (result as Outcome.Ok).value
        assertEquals((1..5).associateWith { "T:$it" }, value.translations)
        // The backup finished the chapter.
        assertEquals(ProviderId.GOOGLE_FREE, value.provider)
        // Finished chunks 1-2 were not resent; 3-5 went to the backup.
        assertEquals(
            listOf(listOf("1"), listOf("2"), listOf("3"), listOf("3"), listOf("4"), listOf("5")),
            fake.receivedUnitIds,
        )
        assertEquals(
            listOf(
                ProviderId.OPENAI_COMPATIBLE,
                ProviderId.OPENAI_COMPATIBLE,
                ProviderId.OPENAI_COMPATIBLE,
                ProviderId.GOOGLE_FREE,
                ProviderId.GOOGLE_FREE,
                ProviderId.GOOGLE_FREE,
            ),
            fake.receivedProviders,
        )
        // Partial progress is dropped once the chapter completes.
        assertTrue(
            store.loadValid(partialTranslationKey(request), request.units).blocks.isEmpty(),
        )
    }

    @Test
    fun `fallback provider retries only blocks missing from a chunk`() = runTest {
        val store = tempStore()
        val fake = FakeEngine(
            omitUnitId = "2",
            omitProvider = ProviderId.OPENAI_COMPATIBLE,
        )
        val engine = ResumableTranslationEngine(
            delegate = fake,
            store = { store },
            chunkChars = { 4_000 },
            fallbackProvider = { ProviderId.GOOGLE_FREE },
        )
        val request = request(units(3))

        val result = engine.translateChapter(request)

        assertTrue(result is Outcome.Ok)
        assertEquals(
            (1..3).associateWith { "T:$it" },
            (result as Outcome.Ok).value.translations,
        )
        assertEquals(
            listOf(listOf("1", "2", "3"), listOf("2")),
            fake.receivedUnitIds,
        )
        assertEquals(
            listOf(ProviderId.OPENAI_COMPATIBLE, ProviderId.GOOGLE_FREE),
            fake.receivedProviders,
        )
    }

    @Test
    fun `fallback equal to the primary provider does not retry`() = runTest {
        val store = tempStore()
        val fake = FakeEngine(failUnitId = "1")
        val engine = ResumableTranslationEngine(
            delegate = fake,
            store = { store },
            chunkChars = { 256 },
            fallbackProvider = { ProviderId.OPENAI_COMPATIBLE },
        )

        val result = engine.translateChapter(request(units(2)))

        assertTrue(result is Outcome.Err)
        assertEquals(1, fake.receivedUnitIds.size)
    }

    @Test
    fun `stale blank and expired blocks are not reused`() = runTest {
        var clock = 1_000_000L
        val store = tempStore(now = { clock }, ttlMs = 10_000)
        val units = units(3)
        store.save(
            "key",
            units,
            mapOf(1 to "one", 2 to "Error: quota exceeded", 3 to "three"),
        )

        // Error-marker text was never stored.
        assertEquals(mapOf(1 to "one", 3 to "three"), store.loadValid("key", units).blocks)

        // Changed source text invalidates its block.
        val changed = units.map {
            if (it.id == "1") it.copy(text = "rewritten paragraph") else it
        }
        val changedResult = store.loadValid("key", changed)
        assertEquals(mapOf(3 to "three"), changedResult.blocks)
        assertEquals(1, changedResult.missReasons[PartialTranslationStore.MISS_HASH_CHANGED])

        // Past the TTL nothing is reused.
        clock += 20_000
        val expired = store.loadValid("key", units)
        assertTrue(expired.blocks.isEmpty())
        assertEquals(1, expired.missReasons[PartialTranslationStore.MISS_EXPIRED])
        assertEquals(2, expired.missReasons[PartialTranslationStore.MISS_MISSING])
    }

    @Test
    fun `clearAll empties the partial store`() = runTest {
        val store = tempStore()
        val units = units(2)
        store.save("key", units, mapOf(1 to "one", 2 to "two"))
        assertEquals(2, store.blockCount.value)

        store.clearAll()

        assertEquals(0, store.blockCount.value)
        assertTrue(store.loadValid("key", units).blocks.isEmpty())
    }

    @Test
    fun `chunking respects the character budget`() {
        val chunks = chunkUnits(units(5), maxChars = 64)
        assertTrue(chunks.size > 1)
        assertEquals((1..5).map { it.toString() }, chunks.flatten().map { it.id })
        for (chunk in chunks) {
            assertTrue(chunk.sumOf { it.text.length + 16 } <= 64 || chunk.size == 1)
        }
    }
}
