package ranarth.yomika.core.host

// Hidden WebView fetch for plugins that need the page's own JS to pass a
// captcha and then read the resulting HTML (dood's Turnstile gate). The host
// implementation lives in :app; core only sees this seam.
//
// Returns null when the fetch is blocked (SSRF), times out, hits a Cloudflare
// challenge or cannot run; never throws for those — a plugin treats null as
// "no result".
//
// `click` is a CSS selector (plain or the plugin's jQuery form, already
// extracted/validated by WebviewClickSelector), never plugin JS: the host
// builds and runs the click script itself. The one deliberate exception
// is evaluate() (`webview_eval`), whose whole purpose is plugin JS.
interface WebviewFetcher {
    suspend fun fetch(
        url: String,
        click: String?,
        expect: String?,
        timeoutMs: Long,
    ): String?

    /**
     * Hidden-page capture: click/wait/settle, then report the DOM plus every
     * captured request (and an optional fetch/XHR probe). Default no-op so a
     * host that only wired [fetch] keeps working.
     */
    suspend fun capture(
        url: String,
        options: WebviewCaptureOptions,
        timeoutMs: Long,
    ): WebviewCaptureResult? = null

    /**
     * Run [script] in a hidden page at [url] and return its awaited result.
     *
     * [script] is an async function BODY: it may use `await` and must
     * `return` a JSON-serializable value (undefined becomes null). The
     * host wraps it, polls for completion within [timeoutMs] and always
     * destroys the WebView. Default: unavailable, so hosts that only wired
     * fetch/capture keep working and plugins get a classifiable error
     * instead of a hang.
     */
    suspend fun evaluate(
        url: String,
        script: String,
        options: WebviewJsOptions,
        timeoutMs: Long,
    ): WebviewJsResult = WebviewJsResult.failure("unavailable")
}
