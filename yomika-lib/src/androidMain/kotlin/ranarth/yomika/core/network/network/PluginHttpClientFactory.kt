package ranarth.yomika.core.network

import ranarth.yomika.core.host.Logger
import ranarth.yomika.core.network.security.DohConfig
import ranarth.yomika.core.network.security.createEngineDns
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp

// PluginHttpClientFactory: Android picks the OkHttp engine and routes every
// hostname through the selected DoH provider wrapped in SafeDns. The
// wrapper rejects private/loopback answers at connect time and OkHttp then
// connects to exactly those validated addresses (IP pinning).
// safeDns=true is the plugin runtime only; user-configured lanes (repo/install/
// update, translation, images) pass false. The hidden `webview_fetch` fetcher
// has its own pre-connect SsrfGuard and does not call this factory.
actual fun createEngine(
    logger: Logger?,
    safeDns: Boolean,
    allowedHosts: Set<String>,
    dohConfig: () -> DohConfig,
): HttpClientEngine = OkHttp.create {
    dns = createEngineDns(safeDns, { message -> logger?.d(TAG, message) }, allowedHosts, dohConfig)
}

private const val TAG = "network"
