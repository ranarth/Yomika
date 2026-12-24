package ranarth.yomika.app.features.network.webview

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import ranarth.yomika.app.di.host.MiruCoreLogger
import ranarth.yomika.app.di.host.parseCookieHeader
import ranarth.yomika.core.host.WebviewClickSelector
import ranarth.yomika.core.host.WebviewScripts
import ranarth.yomika.core.host.WebviewFetcher
import ranarth.yomika.core.host.WebviewFetchLimit
import ranarth.yomika.core.log.MiruLog
import ranarth.yomika.core.host.CaptureStep
import ranarth.yomika.core.host.CapturedRequest
import ranarth.yomika.core.host.WebviewCaptureOptions
import ranarth.yomika.core.host.WebviewCaptureResult
import ranarth.yomika.core.host.WebviewJsOptions
import ranarth.yomika.core.host.WebviewJsResult
import ranarth.yomika.core.media.MediaSniffer
import ranarth.yomika.core.network.PluginUserAgentRegistry
import ranarth.yomika.core.network.cf.CfChallengeRequiredException
import ranarth.yomika.core.network.cf.CfGate
import ranarth.yomika.core.network.cf.CloudflareDetector
import ranarth.yomika.core.network.security.SsrfGuard
import ranarth.yomika.core.network.security.SsrfVerdict
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener

// Hidden WebView for plugins that need the page's own JS to pass a captcha and
// hand back the resulting HTML (dood's Turnstile gate). No Activity, no visible
// UI, no second CF screen: a challenge or timeout ends the fetch with null.
//
// Threading: the calling plugin session worker (NetworkBindings.runBlocking)
// waits on its own thread; the WebView itself is constructed, driven and
// destroyed on Main. Everything that can block — the https + resolved-address
// pre-flight, DNS for subresources, the CF gate and every CookieManager flush/
// get — runs on IO. NEVER call fetch() from Main: the pre-flight can spend the
// whole resolver budget (six DoH providers) and would ANR the UI thread.
//
// Subresources: every request — main frame, iframe, worker, XHR, WebSocket,
// img — is blocked unless it is https AND its resolved address is public. The
// per-host verdict cache keeps a page's repeated subresources from re-resolving
// the same host.
//
// Accepted risks (unchanged): a WebView has no SafeDns hook, so the page's own
// connection re-resolves the host — a DNS-rebinding host can answer the guard
// with a public address and then connect to a private one; and the OS resolver
// used here may differ from the WebView's resolver.
internal class AndroidWebviewFetcher(
    context: Context,
    private val sourceId: String,
    private val ssrfGuard: SsrfGuard,
    private val cfGate: CfGate,
    // Visible capture (manual=true) on the existing CF screen; null in hosts
    // without it, where `manual` falls back to the hidden lane.
    private val manualCapture: (suspend (String, WebviewCaptureOptions) -> WebviewCaptureResult?)? = null,
) : WebviewFetcher {

    private val context = context.applicationContext

    // WebView background threads call shouldInterceptRequest for every
    // subresource; one DNS pass per host per TTL instead of one per request.
    private val verdictCache = ConcurrentHashMap<String, CachedVerdict>()

    // Per-source gate (one fetcher instance is created per plugin source):
    // one fetch in flight and at most WebviewFetchLimit.MAX_PER_WINDOW
    // launches per minute. State is guarded by rateLock; release() runs in a
    // finally so a cancelled fetch cannot wedge the source.
    private val rateLock = Any()
    private var inFlight = 0
    private val fetchStarts = ArrayDeque<Long>()

    override suspend fun fetch(
        url: String,
        click: String?,
        expect: String?,
        timeoutMs: Long,
    ): String? {
        // KDoc contract: never from Main (blocking DNS + a host lock wait).
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        val startedAt = SystemClock.uptimeMillis()
        val host = hostOf(url)
        // Defence in depth: NetworkBindings already extracted the selector, but
        // nothing that is not a selector may ever reach a page.
        val selector = click?.let { WebviewClickSelector.extract(it) }
        if (click != null && selector == null) return null
        // Over the per-source limit: nil immediately, no WebView is created.
        if (!tryAcquire(startedAt)) {
            MiruCoreLogger.d(TAG, "event=webview-fetch host=$host result=rate-limited")
            return null
        }
        try {
            var cookies = 0
            val html = try {
                // One hidden page per host at a time, sharing the process gate with
                // the plugin HTTP lane: a CF cooldown/lock timeout means null
                // instead of a second solver.
                cfGate.withHostLock(normalizeHostKey(host)) {
                    val scheme = url.substringBefore(':', missingDelimiterValue = "")
                    // Blocking: keep the initial https + resolved-address check off
                    // Main, before any WebView exists.
                    val verdict = withContext(Dispatchers.IO) {
                        if (!scheme.equals("https", ignoreCase = true)) {
                            SsrfVerdict.Blocked("scheme")
                        } else {
                            ssrfGuard.isSafeResolved(url)
                        }
                    }
                    // Seed the cache: the initial navigation and its subresources
                    // reuse this verdict instead of resolving again.
                    rememberVerdict(host, verdict)
                    if (webviewRequestDecision(scheme, verdict, isMainFrame = true) != WebviewRequestDecision.Allow) {
                        return@withHostLock null
                    }
                    val cookieManager = withContext(Dispatchers.IO) { prepareCookies() }
                    try {
                        withContext(Dispatchers.Main.immediate) {
                            val session = WebviewSession(cookieManager, url, selector, expect)
                            try {
                                session.run(timeoutMs.coerceIn(1, MAX_FETCH_MS))
                            } finally {
                                session.close()
                            }
                        }
                    } finally {
                        // Cookie store flush is disk I/O: never on Main, and never
                        // allowed to replace the session result.
                        cookies = try {
                            withContext(NonCancellable + Dispatchers.IO) {
                                val manager = CookieManager.getInstance()
                                manager.flush()
                                parseCookieHeader(manager.getCookie(url)).size
                            }
                        } catch (_: Exception) {
                            0
                        }
                    }
                }
            } catch (_: CfChallengeRequiredException) {
                // Cooldown or lock timeout: the host is being solved elsewhere.
                null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            MiruCoreLogger.d(
                TAG,
                "event=webview-fetch host=$host cookies=$cookies " +
                    "elapsed=${SystemClock.uptimeMillis() - startedAt}ms",
            )
            // Same 25 MB ceiling as PluginHttpClient.maxResponseBytes. Counted in
            // UTF-16 chars so the check never re-encodes the document.
            return html?.takeIf { it.length <= MAX_HTML_CHARS }
        } finally {
            release()
        }
    }

    override suspend fun capture(
        url: String,
        options: WebviewCaptureOptions,
        timeoutMs: Long,
    ): WebviewCaptureResult? {
        // Same threading rule as fetch(): never from Main (blocking DNS).
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        // The human asks for the visible screen explicitly; without a host it
        // stays hidden (documented fallback, never a silent lie). Same
        // https + public-address gate as the hidden lane: the visible screen
        // must not load a private/file URL supplied by a plugin.
        if (options.manual && manualCapture != null) {
            val scheme = url.substringBefore(':', missingDelimiterValue = "")
            val verdict = withContext(Dispatchers.IO) {
                if (!scheme.equals("https", ignoreCase = true)) {
                    SsrfVerdict.Blocked("scheme")
                } else {
                    ssrfGuard.isSafeResolved(url)
                }
            }
            if (webviewRequestDecision(scheme, verdict, isMainFrame = true) !=
                WebviewRequestDecision.Allow
            ) {
                return null
            }
            return manualCapture.invoke(url, options)?.let { result ->
                if ((result.html?.length ?: 0) <= MAX_HTML_CHARS) result else result.copy(html = null)
            }
        }
        val startedAt = SystemClock.uptimeMillis()
        val host = hostOf(url)
        val selector = options.clickSelector?.let { WebviewClickSelector.extract(it) }
        if (options.clickSelector != null && selector == null) return null
        // Multi-click plan: every selector is untrusted plugin text; one bad
        // entry fails the call instead of clicking something unintended.
        val clickPlan = options.clickSelectors.map {
            WebviewClickSelector.extract(it) ?: return null
        }.take(WebviewCaptureOptions.MAX_CLICKS)
        val waitFor = options.waitForSelector?.let { WebviewClickSelector.extract(it) }
        if (options.waitForSelector != null && waitFor == null) return null
        // Queue for a slot instead of an instant nil: reading a manga is a
        // chain of captures (chapter list, pages, next chapter) and a nil
        // here reads to the user as an empty chapter. The wait is bounded
        // so the plugin call budget (90 s) still holds: queue + page budget
        // (30 s max) stays inside it.
        if (!acquireSlot(CAPTURE_QUEUE_WAIT_MS)) {
            MiruCoreLogger.d(TAG, "event=webview-capture host=$host result=rate-limited")
            return null
        }
        try {
            var cookies: String? = null
            val result = try {
                cfGate.withHostLock(normalizeHostKey(host)) {
                    val scheme = url.substringBefore(':', missingDelimiterValue = "")
                    val verdict = withContext(Dispatchers.IO) {
                        if (!scheme.equals("https", ignoreCase = true)) {
                            SsrfVerdict.Blocked("scheme")
                        } else {
                            ssrfGuard.isSafeResolved(url)
                        }
                    }
                    rememberVerdict(host, verdict)
                    if (webviewRequestDecision(scheme, verdict, isMainFrame = true) !=
                        WebviewRequestDecision.Allow
                    ) {
                        return@withHostLock null
                    }
                    val cookieManager = withContext(Dispatchers.IO) { prepareCookies() }
                    try {
                        withContext(Dispatchers.Main.immediate) {
                            val session = WebviewSession(
                                cookieManager,
                                url,
                                selector,
                                options.expect,
                                options.copy(
                                    clickSelector = if (clickPlan.isEmpty()) selector else null,
                                    clickSelectors = clickPlan,
                                    waitForSelector = waitFor,
                                ),
                            )
                            try {
                                session.runCapture(timeoutMs.coerceIn(1, MAX_CAPTURE_MS))
                            } finally {
                                session.close()
                            }
                        }
                    } finally {
                        cookies = try {
                            withContext(NonCancellable + Dispatchers.IO) {
                                val manager = CookieManager.getInstance()
                                manager.flush()
                                manager.getCookie(url)
                            }
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
            } catch (_: CfChallengeRequiredException) {
                null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val hosts = result?.requests
                ?.mapNotNull { hostOf(it.url) }
                ?.distinct()
                ?.take(6)
                ?.joinToString(",")
            MiruCoreLogger.d(
                TAG,
                "event=webview-capture host=$host media=${result?.media?.size ?: 0} " +
                    "requests=${result?.requests?.size ?: 0} " +
                    "html=${result?.html?.length ?: -1} " +
                    "seen=${hosts ?: "-"} " +
                    "elapsed=${SystemClock.uptimeMillis() - startedAt}ms",
            )
            val capped = result?.let {
                if ((it.html?.length ?: 0) <= MAX_HTML_CHARS) it else it.copy(html = null)
            }
            return capped?.copy(cookies = cookies)
        } finally {
            release()
        }
    }

    override suspend fun evaluate(
        url: String,
        script: String,
        options: WebviewJsOptions,
        timeoutMs: Long,
    ): WebviewJsResult {
        // Same threading rule as fetch()/capture(): never from Main.
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return WebviewJsResult.failure("host-error: main thread")
        }
        // Defence in depth: NetworkBindings caps the script, but a direct
        // host caller must not bypass it.
        if (script.isBlank() || script.length > WebviewJsOptions.MAX_SCRIPT_CHARS) {
            return WebviewJsResult.failure("bad-script: empty or oversized")
        }
        val startedAt = SystemClock.uptimeMillis()
        val host = hostOf(url)
        val waitFor = options.waitForSelector?.let { WebviewClickSelector.extract(it) }
        if (options.waitForSelector != null && waitFor == null) {
            return WebviewJsResult.failure("bad-selector")
        }
        // Same bounded queue as capture: eval is part of a reading chain
        // (key extraction, then chapter/pages), so queue for a slot
        // instead of failing instantly; the wait plus the page budget
        // stays inside the plugin call ceiling.
        if (!acquireSlot(CAPTURE_QUEUE_WAIT_MS)) {
            MiruCoreLogger.d(TAG, "event=webview-eval host=$host result=rate-limited")
            return WebviewJsResult.failure("rate-limited")
        }
        try {
            val result = try {
                cfGate.withHostLock(normalizeHostKey(host)) {
                    val scheme = url.substringBefore(':', missingDelimiterValue = "")
                    val verdict = withContext(Dispatchers.IO) {
                        if (!scheme.equals("https", ignoreCase = true)) {
                            SsrfVerdict.Blocked("scheme")
                        } else {
                            ssrfGuard.isSafeResolved(url)
                        }
                    }
                    rememberVerdict(host, verdict)
                    if (webviewRequestDecision(scheme, verdict, isMainFrame = true) !=
                        WebviewRequestDecision.Allow
                    ) {
                        return@withHostLock WebviewJsResult.failure("blocked")
                    }
                    val cookieManager = withContext(Dispatchers.IO) { prepareCookies() }
                    try {
                        withContext(Dispatchers.Main.immediate) {
                            val session = WebviewSession(
                                cookieManager,
                                url,
                                clickSelector = null,
                                expect = null,
                                jsOptions = options.copy(
                                    waitForSelector = waitFor,
                                    settleMs = options.settleMs.coerceIn(0, MAX_EVAL_SETTLE_MS),
                                ),
                            )
                            try {
                                session.runEvaluate(
                                    script,
                                    timeoutMs.coerceIn(1, MAX_EVAL_MS),
                                )
                            } finally {
                                session.close()
                            }
                        }
                    } finally {
                        // Cookie flush is disk I/O: never on Main, never
                        // allowed to replace the eval result.
                        try {
                            withContext(NonCancellable + Dispatchers.IO) {
                                CookieManager.getInstance().flush()
                            }
                        } catch (_: Exception) {
                            // Best effort only.
                        }
                    }
                }
            } catch (_: CfChallengeRequiredException) {
                WebviewJsResult.failure("blocked: cloudflare")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                WebviewJsResult.failure("host-error: ${e.javaClass.simpleName}")
            }
            // Script and result are never logged (they may carry keys).
            MiruCoreLogger.d(
                TAG,
                "event=webview-eval host=$host success=${result.success} " +
                    "error=${result.error?.substringBefore(':') ?: "-"} " +
                    "elapsed=${SystemClock.uptimeMillis() - startedAt}ms",
            )
            return if (result.success &&
                (result.valueJson?.length ?: 0) > WebviewJsOptions.MAX_RESULT_CHARS
            ) {
                WebviewJsResult.failure("result-too-large")
            } else {
                result
            }
        } finally {
            release()
        }
    }

    // Serialized by rateLock: prune the window, consult the pure policy, then
    // take the slot. A rejected call does not consume budget.
    private fun tryAcquire(nowMs: Long): Boolean = synchronized(rateLock) {
        while (fetchStarts.isNotEmpty() && nowMs - fetchStarts.first() >= WebviewFetchLimit.WINDOW_MS) {
            fetchStarts.removeFirst()
        }
        if (!WebviewFetchLimit.allows(inFlight, fetchStarts.toList(), nowMs)) return@synchronized false
        inFlight++
        fetchStarts.addLast(nowMs)
        true
    }

    // Bounded queue for a launch slot (capture lane): polls the same policy
    // tryAcquire enforces, sleeping outside the lock until a slot frees or
    // the wait budget runs out. Cancellation while waiting takes no slot.
    private suspend fun acquireSlot(waitMs: Long): Boolean {
        val waitDeadline = SystemClock.uptimeMillis() + waitMs
        while (true) {
            val now = SystemClock.uptimeMillis()
            if (tryAcquire(now)) return true
            if (now >= waitDeadline) return false
            // Sleep until the oldest launch leaves the window (or a short
            // poll when only the in-flight slot is busy).
            val untilWindowFree = synchronized(rateLock) {
                fetchStarts.firstOrNull()?.let { it + WebviewFetchLimit.WINDOW_MS - now }
            }
            val sleep = minOf(
                waitDeadline - now,
                untilWindowFree?.coerceIn(50L, 1_000L) ?: 250L,
            )
            if (sleep > 0) delay(sleep)
        }
    }

    private fun release() {
        synchronized(rateLock) {
            if (inFlight > 0) inFlight--
        }
    }

    // Shared cookie store (WebViewCookieStore): persist pending writes so the
    // hidden page presents the same session. Disk I/O, never on Main.
    private fun prepareCookies(): CookieManager = CookieManager.getInstance().also {
        it.setAcceptCookie(true)
        it.flush()
    }

    // Runs on a WebView background thread (shouldInterceptRequest), so the DNS
    // it performs cannot block Main.
    private fun addressVerdict(target: Uri): SsrfVerdict {
        val host = normalizeHostKey(target.host)
        if (host.isEmpty()) return SsrfVerdict.Blocked("empty host")
        val now = SystemClock.uptimeMillis()
        verdictCache[host]?.takeIf { now - it.at < VERDICT_TTL_MS }?.let { return it.verdict }
        if (verdictCache.size >= MAX_CACHED_HOSTS) verdictCache.clear()
        return ssrfGuard.isSafeResolved(target.toString()).also {
            verdictCache[host] = CachedVerdict(it, now)
        }
    }

    private fun rememberVerdict(rawHost: String, verdict: SsrfVerdict) {
        val host = normalizeHostKey(rawHost)
        if (host.isNotEmpty()) verdictCache[host] = CachedVerdict(verdict, SystemClock.uptimeMillis())
    }

    private inner class WebviewSession(
        private val cookieManager: CookieManager,
        private val startUrl: String,
        // Validated CSS selector (never plugin JS); the click script is built
        // here, after JSON-escaping.
        private val clickSelector: String?,
        private val expect: String?,
        private val captureOptions: WebviewCaptureOptions? = null,
        // webview_eval lane: DOM storage on (key extraction may read it),
        // popups stay off, no request recording.
        private val jsOptions: WebviewJsOptions? = null,
    ) {
        private val web = WebView(context)
        private var pageFinished = false
        private val closed = AtomicBoolean(false)
        // Filled from shouldInterceptRequest (WebView background thread).
        private val recorder = if (captureOptions?.capture == true) {
            WebviewCaptureRecorder()
        } else {
            null
        }

        // Popup windows opened by the page (window.open/target=_blank).
        private val popups = ArrayList<WebView>()

        // Written from the WebView's interceptor/UI callbacks, read on Main.
        @Volatile
        private var blocked = false
        private var challenged = false
        private var lastHtml: String? = null

        // Shared with popup windows: every WebView of one capture uses the
        // same SSRF policy and writes into one request queue.
        private val client = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                // Main thread: scheme only. DNS belongs to
                // shouldInterceptRequest, which runs on a background thread.
                val block = webviewRequestDecision(
                    request?.url?.scheme,
                    resolvedVerdict = null,
                    isMainFrame = true,
                ) == WebviewRequestDecision.Block
                // Only the top document ending matters for the capture
                // deadline: a popup refused by policy is not the page failing.
                if (block && view === web) blocked = true
                return block
            }

            // Runs before every request on a WebView background thread,
            // including server redirects and subresources. No main-frame
            // filter: an iframe/worker/XHR/img can reach LAN hosts too.
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                val target = request?.url ?: return null
                val scheme = target.scheme
                val verdict = if (scheme.equals("https", ignoreCase = true)) {
                    addressVerdict(target)
                } else {
                    null
                }
                if (webviewRequestDecision(scheme, verdict, request.isForMainFrame) ==
                    WebviewRequestDecision.Allow
                ) {
                    recorder?.record(target, request)
                    return null
                }
                if (request.isForMainFrame && view === web) blocked = true
                return WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    ByteArrayInputStream(ByteArray(0)),
                )
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                // A popup finishing is not the captured document finishing.
                if (view === web) pageFinished = true
            }

            // Probe injection points: onPageStarted is the earliest slot
            // (service-worker registration in the first inline script), and
            // onPageCommitVisible repeats after commit if the first attempt
            // landed in the previous document. The script is idempotent.
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (captureOptions?.probe == true) {
                    view?.evaluateJavascript(WebviewScripts.PROBE, null)
                }
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                if (captureOptions?.probe == true) {
                    view?.evaluateJavascript(WebviewScripts.PROBE, null)
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?,
            ) {
                if (request?.isForMainFrame != true || errorResponse == null) return
                val headers = errorResponse.responseHeaders.orEmpty()
                val cfMitigated = headers.entries
                    .firstOrNull { it.key.equals("cf-mitigated", ignoreCase = true) }?.value
                val server = headers.entries
                    .firstOrNull { it.key.equals("server", ignoreCase = true) }?.value
                if (CloudflareDetector.isChallengeByHeaders(errorResponse.statusCode, server, cfMitigated)) {
                    challenged = true
                }
            }
        }

        // Some hosters open the player with window.open / target=_blank. The
        // hidden page otherwise drops the popup and the capture sees nothing;
        // follow up to MAX_POPUPS windows into the same queue.
        private val chrome = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                if (captureOptions == null || popups.size >= MAX_POPUPS) return false
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                MiruLog.event(
                    "video",
                    "popup-window",
                    "host" to (hostOf(startUrl) ?: "-"),
                    "gesture" to isUserGesture,
                    "popups" to (popups.size + 1),
                )
                val popup = WebView(context)
                cookieManager.setAcceptThirdPartyCookies(popup, true)
                applySettings(popup)
                sizeViewport(popup)
                popup.webViewClient = client
                popup.webChromeClient = this
                popups += popup
                transport.webView = popup
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                if (window == null) return
                popups.remove(window)
                runCatching { window.destroy() }
            }
        }

        private fun applySettings(target: WebView) {
            target.settings.apply {
                javaScriptEnabled = true
                // Turnstile needs JS, not DOM storage: keep the shared profile
                // free of localStorage/sessionStorage/WebSQL. A capture page
                // (probe/localStorage reporting) opts in explicitly.
                domStorageEnabled = captureOptions != null || jsOptions != null
                databaseEnabled = false
                // Fetch lane never opens windows. The capture lane follows
                // popup players (see chrome.onCreateWindow); the budget caps
                // ad popups.
                javaScriptCanOpenWindowsAutomatically = captureOptions != null
                allowFileAccessFromFileURLs = false
                allowUniversalAccessFromFileURLs = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_NO_CACHE
                allowFileAccess = false
                allowContentAccess = false
                if (captureOptions != null) {
                    // Capture lane: pirate players attach media only after an
                    // autoplay attempt. (Mixed content stays NEVER_ALLOW: the
                    // request policy refuses every non-https request anyway,
                    // so allowing it would only promise what cannot be served.)
                    mediaPlaybackRequiresUserGesture = false
                    setSupportMultipleWindows(true)
                }
                // Same UA as the plugin's HTTP lane: a clearance obtained here
                // is fingerprint-bound and must match the next http_get.
                userAgentString = PluginUserAgentRegistry.resolve(sourceId, hostOf(startUrl))
            }
        }

        // A WebView that is never attached or measured has a 0x0 viewport:
        // window.innerHeight is 0, IntersectionObserver never fires and
        // viewport-gated readers (Comix mounts page imgs only for the
        // visible window) render placeholders forever, so the capture
        // returns a shell with no pages. Give every hidden page the real
        // display size before it loads.
        private fun sizeViewport(target: WebView) {
            val metrics = context.resources.displayMetrics
            val width = metrics.widthPixels.takeIf { it > 0 } ?: FALLBACK_VIEWPORT_WIDTH
            val height = metrics.heightPixels.takeIf { it > 0 } ?: FALLBACK_VIEWPORT_HEIGHT
            target.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            target.layout(0, 0, width, height)
        }

        private fun start() {
            // Third-party cookies come from the same shared store; the setter
            // needs this WebView, so it is the one cookie call that stays on
            // Main (it does not touch disk).
            cookieManager.setAcceptThirdPartyCookies(web, true)
            applySettings(web)
            sizeViewport(web)
            // Probe before the page's own scripts, when the platform supports
            // it; onPageStarted/commitVisible below stay as the fallback.
            if (captureOptions?.probe == true &&
                WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
            ) {
                runCatching {
                    WebViewCompat.addDocumentStartJavaScript(
                        web,
                        WebviewScripts.PROBE,
                        setOf("*"),
                    )
                }
            }
            recorder?.let {
                // Installed on first capture, not at app start: touching the
                // WebView provider during application startup ANRs the process.
                ServiceWorkerCapture.install()
                ServiceWorkerCapture.register(runCatching { java.net.URI(startUrl).host }.getOrNull(), it)
            }
            web.webViewClient = client
            web.webChromeClient = chrome
            val extra = LinkedHashMap<String, String>()
            // Initial document only (WebView limitation); Cache-Control stays
            // ours. Values are validated-ish: WebView rejects illegal names by
            // ignoring the map, so blank pairs are dropped here.
            (captureOptions?.headers ?: jsOptions?.headers)?.forEach { (name, value) ->
                // Plugin text: an illegal name/value makes WebView drop the
                // whole header map (or throw), so keep only HTTP-safe pairs.
                if (HEADER_NAME.matches(name) && value.isNotBlank()) {
                    extra[name] = value.replace('\r', ' ').replace('\n', ' ')
                }
            }
            extra["Cache-Control"] = "no-store"
            web.loadUrl(startUrl, extra)
        }

        init {
            try {
                start()
            } catch (e: Exception) {
                // Construction failure must not leak the WebView (same recipe
                // as HiddenCfChallengeUi); we are on Main, destroy synchronously.
                runCatching { web.destroy() }
                throw e
            }
        }

        suspend fun run(timeoutMs: Long): String? {
            val deadline = SystemClock.uptimeMillis() + timeoutMs
            // Same reserve as runCapture: a document that never finishes
            // must not eat the DOM read below.
            val documentDeadline = if (timeoutMs > DOM_READ_RESERVE_MS + MIN_DOCUMENT_WAIT_MS) {
                deadline - DOM_READ_RESERVE_MS
            } else {
                deadline
            }
            awaitDocument(documentDeadline)
            if (blocked || challenged) return null

            clickSelector?.let { selector ->
                // The click navigates: the document on screen is pre-click, so
                // wait for the NEXT document before reading the DOM.
                pageFinished = false
                evaluate(WebviewScripts.click(selector))
                awaitDocument(deadline)
                if (blocked || challenged) return null
            }

            while (true) {
                if (blocked || challenged) return null
                val html = evaluate(WebviewScripts.HTML)
                if (html != null) {
                    // A CF interstitial is not a document: no second screen.
                    if (isCfChallenge(html)) {
                        challenged = true
                        return null
                    }
                    lastHtml = html
                    // `expect` is the post-click marker: only a document that
                    // contains it can satisfy the call.
                    if (expect.isNullOrBlank() || html.contains(expect)) return html
                }
                if (SystemClock.uptimeMillis() >= deadline) break
                delay(POLL_MS)
            }
            // Non-blank expect never matched: null, never the pre-click/last
            // document. A blank expect accepts the last non-CF document.
            return if (expect.isNullOrBlank()) lastHtml else null
        }

        // Capture lane: load, optional waitFor/click, settle, then read the DOM
        // plus every intercepted request. Unlike fetch() a missing `expect`
        // never blocks the result; the HTML is whatever the player shows.
        suspend fun runCapture(timeoutMs: Long): WebviewCaptureResult? {
            val options = captureOptions ?: return null
            val startedAt = SystemClock.uptimeMillis()
            val deadline = startedAt + timeoutMs
            // onPageFinished may never fire on a page with long-lived
            // subresources; waiting for it must not eat the settle + DOM
            // read, or the capture returns html=null (a shell the plugin
            // discards as "pages are empty") even though the DOM was
            // readable the whole time. Reserve settle + read time.
            val reserveMs = options.settleMs + DOM_READ_RESERVE_MS
            val documentDeadline = if (timeoutMs > reserveMs + MIN_DOCUMENT_WAIT_MS) {
                deadline - reserveMs
            } else {
                deadline
            }
            awaitDocument(documentDeadline)
            if (blocked || challenged) return null

            // A selector wait/click that never resolves must not eat the whole
            // budget: the intercepted requests are already the answer. The
            // wait also stops early enough to leave the settle its time.
            options.waitForSelector?.let {
                val waitDeadline = minOf(
                    boundedDeadline(deadline, SELECTOR_WAIT_MS),
                    maxOf(SystemClock.uptimeMillis(), deadline - options.settleMs),
                )
                awaitSelector(it, waitDeadline)
            }

            val steps = ArrayList<CaptureStep>()
            if (options.clickSelectors.isNotEmpty()) {
                // One page session, ordered clicks, per-step request delta.
                for (selector in options.clickSelectors) {
                    val from = recorder?.size ?: 0
                    pageFinished = false
                    evaluate(WebviewScripts.click(selector))
                    // Inline players start without a navigation: a full 8 s
                    // wait per click would eat the whole embed budget.
                    awaitDocument(boundedDeadline(deadline, MULTI_CLICK_NAVIGATION_MS))
                    if (blocked || challenged) return null
                    settleWithin(options.settleMs, deadline)
                    val delta = recorder?.snapshotFrom(from).orEmpty()
                    steps += CaptureStep(requests = delta, media = MediaSniffer.sniff(delta))
                }
            } else if (clickSelector != null) {
                pageFinished = false
                evaluate(WebviewScripts.click(clickSelector))
                // The click usually starts the player inline, so no new
                // document arrives; wait a bounded while, then settle.
                awaitDocument(boundedDeadline(deadline, CLICK_NAVIGATION_MS))
                if (blocked || challenged) return null
                settleWithin(options.settleMs, deadline)
            } else {
                settleWithin(options.settleMs, deadline)
            }

            var html: String? = null
            val expectMarker = options.expect
            // At least one DOM read even when the earlier waits consumed the
            // budget: a readable DOM past the deadline beats html=null.
            while (true) {
                if (blocked || challenged) return null
                html = evaluate(WebviewScripts.HTML)
                if (html != null) {
                    if (isCfChallenge(html)) {
                        challenged = true
                        return null
                    }
                    lastHtml = html
                    val finalUrl = web.url
                    if (expectMarker.isNullOrBlank() ||
                        html.contains(expectMarker) ||
                        finalUrl?.contains(expectMarker) == true
                    ) {
                        break
                    }
                }
                if (SystemClock.uptimeMillis() >= deadline) break
                delay(POLL_MS)
            }
            if (html == null) html = lastHtml
            // A null HTML here means only the DOM read timed out; the capture is
            // still the requests/media the page actually loaded.
            val requests = recorder?.snapshot().orEmpty()
            if (requests.isEmpty() && html == null) return null

            val probeJson = if (options.probe) evaluate(WebviewScripts.PROBE_JSON) else null
            val storage = if (options.probe) WebviewCaptureRecorder.parseStorage(evaluate(WebviewScripts.LOCAL_STORAGE)) else emptyMap()
            return WebviewCaptureResult(
                html = html,
                finalUrl = web.url,
                requests = requests,
                media = MediaSniffer.sniff(requests),
                cookies = null,
                localStorage = storage,
                probeJson = probeJson,
                steps = steps,
            )
        }

        // webview_eval: load, optional waitFor/settle, inject the wrapper,
        // poll for the parked result until the deadline. The page may
        // navigate during eval (result store lost) — that reads as timeout.
        suspend fun runEvaluate(script: String, timeoutMs: Long): WebviewJsResult {
            val options = jsOptions ?: return WebviewJsResult.failure("unavailable")
            val deadline = SystemClock.uptimeMillis() + timeoutMs
            val reserveMs = options.settleMs + DOM_READ_RESERVE_MS
            val documentDeadline = if (timeoutMs > reserveMs + MIN_DOCUMENT_WAIT_MS) {
                deadline - reserveMs
            } else {
                deadline
            }
            awaitDocument(documentDeadline)
            if (blocked) return WebviewJsResult.failure("blocked")
            if (challenged) return WebviewJsResult.failure("blocked: cloudflare")
            options.waitForSelector?.let {
                awaitSelector(it, boundedDeadline(deadline, SELECTOR_WAIT_MS))
            }
            settleWithin(options.settleMs, deadline)
            if (blocked) return WebviewJsResult.failure("blocked")
            if (challenged) return WebviewJsResult.failure("blocked: cloudflare")
            val token = "t" + SystemClock.uptimeMillis().toString(36) +
                (0..999999).random().toString(36)
            evaluate(WebviewScripts.evalWrapper(token, script))
                ?: return WebviewJsResult.failure("host-error: inject failed")
            try {
                while (true) {
                    if (blocked) return WebviewJsResult.failure("blocked")
                    if (challenged) return WebviewJsResult.failure("blocked: cloudflare")
                    val raw = evaluate(WebviewScripts.evalPoll(token))
                    if (raw != null && raw != "null") {
                        val obj = runCatching { JSONObject(raw) }.getOrNull()
                        if (obj != null && obj.optBoolean("done")) {
                            return if (obj.optBoolean("ok")) {
                                WebviewJsResult.ok(obj.optString("value", "null"))
                            } else {
                                WebviewJsResult.failure(
                                    obj.optString("error").ifBlank { "js-error" },
                                )
                            }
                        }
                    }
                    if (SystemClock.uptimeMillis() >= deadline) {
                        return WebviewJsResult.failure("timeout")
                    }
                    delay(EVAL_POLL_MS)
                }
            } finally {
                // Best effort: the WebView is destroyed right after anyway.
                runCatching { evaluate(WebviewScripts.evalCleanup(token)) }
            }
        }

        private suspend fun awaitSelector(selector: String, deadline: Long) {
            val script = WebviewScripts.selectorPresent(selector)
            while (SystemClock.uptimeMillis() < deadline && !blocked && !challenged) {
                if (evaluate(script) == "1") return
                delay(POLL_MS)
            }
        }

        private fun boundedDeadline(overall: Long, waitMs: Long): Long =
            minOf(overall, SystemClock.uptimeMillis() + waitMs)

        // The settle is part of the page budget, not on top of it.
        private suspend fun settleWithin(settleMs: Long, deadline: Long) {
            if (settleMs <= 0) return
            val remaining = (deadline - SystemClock.uptimeMillis()).coerceAtLeast(0)
            if (remaining > 0) delay(minOf(settleMs, remaining))
        }

        // shouldInterceptRequest runs on a WebView background thread; the queue
        // is the only cross-thread state besides the volatile flags.
        private suspend fun awaitDocument(deadline: Long) {
            while (!pageFinished && !blocked && !challenged && SystemClock.uptimeMillis() < deadline) {
                delay(POLL_MS)
            }
        }

        // Idempotent: a cancelled fetch and its timeout path must not destroy
        // the same WebView twice. Every step is isolated so a throwing call
        // (already-detached WebView) cannot skip destroy().
        fun close() {
            if (!closed.compareAndSet(false, true)) return
            recorder?.let {
                ServiceWorkerCapture.unregister(runCatching { java.net.URI(startUrl).host }.getOrNull(), it)
            }
            popups.toList().forEach { runCatching { it.destroy() } }
            popups.clear()
            runCatching { web.stopLoading() }
            runCatching { web.loadUrl("about:blank") }
            runCatching { web.clearHistory() }
            runCatching { (web.parent as? ViewGroup)?.removeView(web) }
            runCatching { web.destroy() }
        }

        private suspend fun evaluate(script: String): String? =
            withTimeoutOrNull(EVAL_TIMEOUT_MS) {
                suspendCancellableCoroutine<String?> { cont ->
                    web.evaluateJavascript(script) { value ->
                        if (cont.isActive) cont.resume(WebviewCaptureRecorder.decodeJsString(value))
                    }
                }
            }
    }

    private data class CachedVerdict(val verdict: SsrfVerdict, val at: Long)

    private companion object {
        const val TAG = "webview"
        const val POLL_MS = 500L
        const val MAX_FETCH_MS = 20_000L
        const val MAX_CAPTURE_MS = 30_000L
        const val MAX_EVAL_MS = 45_000L
        const val MAX_EVAL_SETTLE_MS = 15_000L
        // Capture queue wait: with the 30 s page budget this stays inside
        // the plugin's 90 s call ceiling.
        const val CAPTURE_QUEUE_WAIT_MS = 40_000L
        // Time kept back from the document wait for the final DOM read, and
        // the shortest document wait worth reserving against.
        const val DOM_READ_RESERVE_MS = 3_000L
        const val MIN_DOCUMENT_WAIT_MS = 5_000L
        const val FALLBACK_VIEWPORT_WIDTH = 1080
        const val FALLBACK_VIEWPORT_HEIGHT = 1920
        // A missing waitFor/click target still leaves time to settle and report
        // the requests the page already made.
        const val SELECTOR_WAIT_MS = 10_000L
        const val CLICK_NAVIGATION_MS = 8_000L
        const val MULTI_CLICK_NAVIGATION_MS = 1_500L
        const val EVAL_TIMEOUT_MS = 2_000L
        const val EVAL_POLL_MS = 250L
        // PluginHttpClient.maxResponseBytes parity: over the cap the document
        // is not handed to the plugin at all.
        const val MAX_HTML_CHARS = 25 * 1024 * 1024
        const val VERDICT_TTL_MS = 5 * 60 * 1000L
        const val MAX_CACHED_HOSTS = 128
        const val MAX_POPUPS = 3
        private val HEADER_NAME = Regex("[A-Za-z0-9-]{1,64}")
        fun hostOf(url: String): String = runCatching { java.net.URI(url).host }
            .getOrNull()
            ?: url.substringAfter("://").substringBefore('/')

        // Same key PluginHttpClient uses for Cooldown/host locks (core
        // normalizeHost: lowercase, no www, no port). Duplicated because that
        // helper is internal to :yomika-lib.
        fun normalizeHostKey(raw: String?): String =
            raw.orEmpty().trim('[', ']').lowercase().removePrefix("www.")

        // evaluateJavascript delivers a JSON-encoded value; the plugin matches
        // raw HTML patterns, so decode it before returning.
        fun isCfChallenge(html: String): Boolean =
            CloudflareDetector().isChallenge(403, html, null, requestUrl = null)
    }
}
