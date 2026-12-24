package ranarth.yomika.core.engine

import ranarth.yomika.core.api.ContentType
import ranarth.yomika.core.api.PluginMetadata
import ranarth.yomika.core.engine.binding.NetworkBindings
import ranarth.yomika.core.host.FakeCookieStore
import ranarth.yomika.core.host.FakeSystemInfo
import ranarth.yomika.core.host.RecordingLogger
import ranarth.yomika.core.host.WebviewFetcher
import ranarth.yomika.core.host.WebviewJsOptions
import ranarth.yomika.core.host.WebviewJsResult
import ranarth.yomika.core.host.WebviewScripts
import ranarth.yomika.core.network.PluginHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WebviewEvalBindingTest {

    private val metadata = PluginMetadata(
        id = "ranarth.yomika.demo",
        name = "Demo",
        baseUrl = "https://example.com",
        contentType = ContentType.MANGA,
        language = "en",
        api = 1,
        version = "0.1.0",
        sha256 = "abc",
    )

    private fun session(script: String, fetcher: WebviewFetcher?): LuaSession {
        val client = PluginHttpClient(
            metadata = metadata,
            systemInfo = FakeSystemInfo(),
            cookieStore = FakeCookieStore(),
            logger = RecordingLogger(),
            engine = MockEngine { respond("unused") },
        )
        val s = createLuaSession("ranarth.yomika.demo", script)
        NetworkBindings(client, "ranarth.yomika.demo", webviewFetcher = fetcher).install(s)
        return s
    }

    private fun fetcher(
        evaluate: suspend (String, String, WebviewJsOptions, Long) -> WebviewJsResult,
    ): WebviewFetcher = object : WebviewFetcher {
        override suspend fun fetch(
            url: String,
            click: String?,
            expect: String?,
            timeoutMs: Long,
        ): String? = null

        override suspend fun evaluate(
            url: String,
            script: String,
            options: WebviewJsOptions,
            timeoutMs: Long,
        ): WebviewJsResult = evaluate(url, script, options, timeoutMs)
    }

    @Test
    fun absentWithoutFetcher() {
        val s = session("function check() return type(webview_eval) end", fetcher = null)
        val result = s.call("check", emptyList())
        s.dispose()
        assertEquals(LuaData.LuaStr("nil"), result.data)
    }

    @Test
    fun mapsOptionsAndDecodesJsonValue() {
        var seenUrl: String? = null
        var seenScript: String? = null
        var seen: WebviewJsOptions? = null
        var seenTimeout = 0L
        val s = session(
            """
            function get()
                local r = webview_eval("https://example.com/", "return await window.key()", {
                    waitFor = "#app", settle = 999999, timeout = 5000,
                    headers = { Referer = "https://example.com/" },
                })
                if not r.success then return "err:" .. r.error end
                return r.value.key .. "|" .. r.value.n .. "|" .. tostring(r.value.ok)
            end
            """.trimIndent(),
            fetcher { url, script, options, timeout ->
                seenUrl = url
                seenScript = script
                seen = options
                seenTimeout = timeout
                WebviewJsResult.ok("""{"key":"abc","n":42,"ok":true}""")
            },
        )
        val data = s.call("get", emptyList()).data
        s.dispose()
        assertEquals("https://example.com/", seenUrl)
        assertEquals("return await window.key()", seenScript)
        assertEquals("#app", seen?.waitForSelector)
        assertEquals(15_000L, seen?.settleMs, "settle is clamped")
        assertEquals("https://example.com/", seen?.headers?.get("Referer"))
        assertEquals(5_000L, seenTimeout)
        assertEquals(LuaData.LuaStr("abc|42.0|true"), data)
    }

    @Test
    fun jsErrorAndTimeoutAreClassifiable() {
        val s = session(
            """
            function get()
                local r = webview_eval("https://example.com/", "throw new Error('x')")
                return tostring(r.success) .. "|" .. r.error
            end
            """.trimIndent(),
            fetcher { _, _, _, _ -> WebviewJsResult.failure("js-error: Error: x") },
        )
        assertEquals(LuaData.LuaStr("false|js-error: Error: x"), s.call("get", emptyList()).data)
        s.dispose()

        val timedOut = session(
            """
            function get()
                local r = webview_eval("https://example.com/", "return 1", { timeout = 1000 })
                return tostring(r.success) .. "|" .. r.error
            end
            """.trimIndent(),
            fetcher { _, _, _, _ -> WebviewJsResult.failure("timeout") },
        )
        assertEquals(LuaData.LuaStr("false|timeout"), timedOut.call("get", emptyList()).data)
        timedOut.dispose()
    }

    @Test
    fun blankAndOversizedScriptsNeverReachHost() {
        var calls = 0
        val s = session(
            """
            function get()
                local a = webview_eval("https://example.com/", "   ")
                local b = webview_eval("https://example.com/", string.rep("x", 70000))
                return a.error:sub(1, 10) .. "|" .. b.error:sub(1, 10)
            end
            """.trimIndent(),
            fetcher { _, _, _, _ ->
                calls++
                WebviewJsResult.ok("null")
            },
        )
        assertEquals(LuaData.LuaStr("bad-script|bad-script"), s.call("get", emptyList()).data)
        assertEquals(0, calls)
        s.dispose()
    }

    @Test
    fun unsupportedHostReportsUnavailable() {
        val legacy = object : WebviewFetcher {
            override suspend fun fetch(
                url: String,
                click: String?,
                expect: String?,
                timeoutMs: Long,
            ): String? = null
        }
        val s = session(
            """
            function get()
                local r = webview_eval("https://example.com/", "return 1")
                return tostring(r.success) .. "|" .. r.error
            end
            """.trimIndent(),
            legacy,
        )
        assertEquals(LuaData.LuaStr("false|unavailable"), s.call("get", emptyList()).data)
        s.dispose()
    }

    @Test
    fun wrapperParksAwaitedResultAndCapturesErrors() {
        val wrapper = WebviewScripts.evalWrapper("tok123", "return await Promise.resolve(7);")
        assertTrue(wrapper.contains("__yomikaEval"))
        assertTrue(wrapper.contains("tok123"))
        assertTrue(wrapper.contains("return await Promise.resolve(7);"))
        assertTrue(wrapper.contains("js-error:"))
        assertTrue(wrapper.contains("not-serializable:"))
        assertTrue(WebviewScripts.evalPoll("tok123").contains("tok123"))
        assertFailsWith<IllegalArgumentException> { WebviewScripts.evalWrapper("bad-token!", "return 1") }
        assertFailsWith<IllegalArgumentException> { WebviewScripts.evalPoll("") }
    }
}
