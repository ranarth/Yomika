package ranarth.yomika.app.features.network.webview

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

// Regression: webview_eval existed in Lua and WebviewSession.runEvaluate
// existed in the Android host, but AndroidWebviewFetcher never overrode
// WebviewFetcher.evaluate(), so every call fell through to the interface
// default ("unavailable"). The Android host cannot run in a JVM unit
// test, so this pins the wiring at source level; behaviour (timeout,
// JS error, cleanup) is covered by the binding/wrapper tests in
// :yomika-lib and needs an on-device check.
class AndroidWebviewEvaluateWiringTest {

    private val source: String = run {
        val root = generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").isFile }
            ?: error("repo root not found")
        File(
            root,
            "app/src/main/java/ranarth/yomika/app/features/network/webview/" +
                "AndroidWebviewFetcher.kt",
        ).readText()
    }

    @Test
    fun evaluateOverrideConnectsToRunEvaluate() {
        assertTrue(source.contains("override suspend fun evaluate("))
        assertTrue(source.contains("session.runEvaluate("))
        assertTrue(source.contains("jsOptions = options.copy("))
    }

    @Test
    fun evaluateKeepsHostGuards() {
        val body = source.substringAfter("override suspend fun evaluate(")
            .substringBefore("// Serialized by rateLock")
        // URL safety, launch limit, main-thread session, cleanup and
        // classified failures must stay on this lane.
        assertTrue(body.contains("ssrfGuard.isSafeResolved(url)"))
        assertTrue(body.contains("acquireSlot(CAPTURE_QUEUE_WAIT_MS)"))
        assertTrue(body.contains("Dispatchers.Main.immediate"))
        assertTrue(body.contains("session.close()"))
        assertTrue(body.contains("WebviewJsResult.failure(\"rate-limited\")"))
        assertTrue(body.contains("WebviewJsResult.failure(\"blocked\")"))
        assertTrue(body.contains("throw e"))
    }
}
