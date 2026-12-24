package ranarth.yomika.app.features.kotatsu.data

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Base64
import android.webkit.WebView
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.koitharu.kotatsu.parsers.MangaLoaderContext
import org.koitharu.kotatsu.parsers.bitmap.Bitmap
import org.koitharu.kotatsu.parsers.bitmap.Rect
import org.koitharu.kotatsu.parsers.config.ConfigKey
import org.koitharu.kotatsu.parsers.config.MangaSourceConfig
import org.koitharu.kotatsu.parsers.model.MangaSource
import org.koitharu.kotatsu.parsers.network.UserAgents
import kotlin.coroutines.resume

/**
 * Host implementation of kotatsu-parsers' [MangaLoaderContext], modeled on
 * Kotatsu's own MangaLoaderContextImpl: OkHttp + cookie jar, per-source
 * config persisted in SharedPreferences, WebView for evaluateJs, and an
 * android.graphics.Bitmap wrapper for image descrambling.
 */
class KotatsuLoaderContext(context: Context) : MangaLoaderContext() {

    private val appContext = context.applicationContext

    override val cookieJar: CookieJar = InMemoryCookieJar()

    override val httpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    @Deprecated("Provide a base url")
    override suspend fun evaluateJs(script: String): String? = evaluateJs("", script)

    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun evaluateJs(baseUrl: String, script: String): String? =
        withTimeoutOrNull(JS_TIMEOUT_MS) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    val webView = WebView(appContext)
                    webView.settings.javaScriptEnabled = true
                    webView.loadDataWithBaseURL(
                        baseUrl.ifBlank { null },
                        "<html><head></head><body></body></html>",
                        "text/html",
                        "UTF-8",
                        null,
                    )
                    webView.evaluateJavascript(script) { value ->
                        // evaluateJavascript returns a JSON-encoded value.
                        val result = value
                            ?.removeSurrounding("\"")
                            ?.takeIf { it != "null" }
                        webView.destroy()
                        if (cont.isActive) cont.resume(result)
                    }
                    cont.invokeOnCancellation { webView.destroy() }
                }
            }
        }

    override fun getDefaultUserAgent(): String = UserAgents.FIREFOX_MOBILE

    override fun getConfig(source: MangaSource): MangaSourceConfig =
        PrefsSourceConfig(appContext, source.name)

    override fun encodeBase64(data: ByteArray): String =
        Base64.encodeToString(data, Base64.NO_WRAP)

    override fun decodeBase64(data: String): ByteArray =
        Base64.decode(data, Base64.DEFAULT)

    override fun getPreferredLocales(): List<Locale> =
        listOf(Locale.getDefault(), Locale.ENGLISH).distinct()

    override fun redrawImageResponse(
        response: Response,
        redraw: (image: Bitmap) -> Bitmap,
    ): Response {
        val body = response.body ?: return response
        val decoded = BitmapFactory.decodeStream(body.byteStream()) ?: return response
        val mutable = decoded.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
        val result = (redraw(AndroidBitmap(mutable)) as AndroidBitmap).bitmap
        val out = ByteArrayOutputStream()
        result.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, out)
        return response.newBuilder()
            .body(out.toByteArray().toResponseBody("image/jpeg".toMediaType()))
            .build()
    }

    override fun createBitmap(width: Int, height: Int): Bitmap = AndroidBitmap(
        android.graphics.Bitmap.createBitmap(
            width.coerceAtLeast(1),
            height.coerceAtLeast(1),
            android.graphics.Bitmap.Config.ARGB_8888,
        ),
    )

    private companion object {
        const val JS_TIMEOUT_MS = 4_000L
    }
}

private class AndroidBitmap(
    val bitmap: android.graphics.Bitmap,
) : Bitmap {
    override val width: Int get() = bitmap.width
    override val height: Int get() = bitmap.height

    override fun drawBitmap(sourceBitmap: Bitmap, src: Rect, dst: Rect) {
        val source = (sourceBitmap as AndroidBitmap).bitmap
        Canvas(bitmap).drawBitmap(
            source,
            android.graphics.Rect(src.left, src.top, src.right, src.bottom),
            android.graphics.Rect(dst.left, dst.top, dst.right, dst.bottom),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
    }
}

/** Session-only cookie jar; parsers set/read cookies through OkHttp. */
private class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val list = store.getOrPut(url.host) { mutableListOf() }
        synchronized(list) {
            cookies.forEach { cookie ->
                list.removeAll { it.name == cookie.name && it.domain == cookie.domain }
                if (cookie.expiresAt > System.currentTimeMillis()) list.add(cookie)
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        return store.values.flatten().filter { it.expiresAt > now && it.matches(url) }
    }
}

/** Per-source parser config (domain, user agent, ...) in SharedPreferences. */
private class PrefsSourceConfig(
    context: Context,
    sourceName: String,
) : MangaSourceConfig {
    private val prefs = context.getSharedPreferences(
        "kotatsu_source_$sourceName",
        Context.MODE_PRIVATE,
    )

    @Suppress("UNCHECKED_CAST")
    override fun <T> get(key: ConfigKey<T>): T {
        val stored = prefs.all[key.key]
        return (stored as? T) ?: key.defaultValue
    }
}
