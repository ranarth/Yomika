package ranarth.yomika.translator.translator

import ranarth.yomika.translator.ProviderId
import ranarth.yomika.translator.TranslationError
import ranarth.yomika.translator.internal.fallbackCooldown
import ranarth.yomika.translator.internal.modelChain
import ranarth.yomika.translator.internal.orderByCooldown
import ranarth.yomika.translator.internal.shouldFallback
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class FallbackModelsTest {

    @Test
    fun chainIsPrimaryThenFallbacksInOrder() {
        assertEquals(
            listOf("main", "gpt-4o-mini", "deepseek-reasoner"),
            modelChain("main", listOf(" gpt-4o-mini ", "deepseek-reasoner")),
        )
    }

    @Test
    fun chainDropsBlanksDuplicatesPrimaryAndCapsAtFive() {
        assertEquals(
            listOf("main", "a", "b", "c", "d", "e"),
            modelChain(
                "main",
                listOf("", "main", "a", "a", "b", "c", "d", "e", "f"),
            ),
        )
        assertEquals(listOf("main"), modelChain("main", emptyList()))
    }

    @Test
    fun coolingModelsMoveToBackKeepingOrder() {
        assertEquals(
            listOf("b", "d", "a", "c"),
            orderByCooldown(listOf("a", "b", "c", "d"), setOf("a", "c")),
        )
        assertEquals(
            listOf("a", "b"),
            orderByCooldown(listOf("a", "b"), emptySet()),
        )
    }

    @Test
    fun endpointFailuresDoNotFallbackButModelFailuresDo() {
        val id = ProviderId.OPENAI_COMPATIBLE
        assertFalse(shouldFallback(TranslationError.LocalNetworkRequired(id)))
        assertFalse(shouldFallback(TranslationError.CleartextNotAllowed(id)))
        assertFalse(shouldFallback(TranslationError.Cancelled))
        assertTrue(shouldFallback(TranslationError.RateLimited(id)))
        assertTrue(shouldFallback(TranslationError.Server(id, 503)))
        assertTrue(shouldFallback(TranslationError.InvalidRequest(id, "HTTP 404")))
        assertTrue(shouldFallback(TranslationError.InvalidResponse(id, "bad json")))
        assertTrue(shouldFallback(TranslationError.ContentBlocked(id)))
        assertTrue(shouldFallback(TranslationError.Network(id, "timeout")))
    }

    @Test
    fun cooldownIsLongerWhenRateLimited() {
        val id = ProviderId.OPENAI_COMPATIBLE
        assertEquals(25.seconds, fallbackCooldown(TranslationError.RateLimited(id)))
        assertEquals(3.seconds, fallbackCooldown(TranslationError.Server(id, 500)))
    }
}
