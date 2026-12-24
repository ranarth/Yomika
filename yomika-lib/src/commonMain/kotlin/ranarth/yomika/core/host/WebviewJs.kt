package ranarth.yomika.core.host

/**
 * Options for `webview_eval` — run plugin-supplied JavaScript in a hidden
 * page and return its (awaited) result.
 *
 * Unlike `webview_fetch`/`webview_capture`, where only validated CSS
 * selectors reach the page, this lane deliberately executes plugin JS in
 * the page's origin: some sites only expose dynamic keys/values to their
 * own scripts, and a plugin must run code there to read them. The host
 * still enforces https + public-address (SSRF) policy, the per-source
 * launch limit, script/result size caps and the timeout; the WebView is
 * created, driven and destroyed by the host, never handed to the plugin.
 */
data class WebviewJsOptions(
    /** Validated CSS selector to wait for before evaluating; null = no wait. */
    val waitForSelector: String? = null,
    /** Milliseconds to wait after the document (and waitFor) before evaluating. */
    val settleMs: Long = 0L,
    /** Extra headers for the INITIAL document request only (WebView limit). */
    val headers: Map<String, String> = emptyMap(),
) {
    companion object {
        /** Plugin script cap: key extraction snippets are small. */
        const val MAX_SCRIPT_CHARS = 64 * 1024

        /** JSON-encoded result cap handed back to the plugin. */
        const val MAX_RESULT_CHARS = 1024 * 1024
    }
}

/**
 * Outcome of one `webview_eval`. Exactly one of [valueJson]/[error] is set
 * on the paths the host can classify; [success] distinguishes a JS
 * `return null`/`undefined` (success, valueJson "null") from a failure.
 *
 * [error] is a stable machine-readable prefix plus detail, e.g.
 * "timeout", "js-error: ReferenceError: x is not defined",
 * "blocked", "rate-limited", "unavailable", "result-too-large",
 * "not-serializable". Plugins match the prefix, never the detail.
 */
data class WebviewJsResult(
    val success: Boolean,
    /** JSON encoding of the awaited return value; null on failure. */
    val valueJson: String?,
    val error: String?,
) {
    companion object {
        fun ok(valueJson: String): WebviewJsResult = WebviewJsResult(true, valueJson, null)
        fun failure(error: String): WebviewJsResult = WebviewJsResult(false, null, error)
    }
}
