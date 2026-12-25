package ranarth.yomika.translator.internal

import io.ktor.http.Parameters
import io.ktor.http.URLBuilder
import io.ktor.http.formUrlEncode

internal fun urlWithQuery(base: String, params: List<Pair<String, String>>): String =
    URLBuilder(base).apply {
        for ((name, value) in params) parameters.append(name, value)
    }.buildString()

/** `host[:port]` of an absolute URL for logs; null when unparseable. */
internal fun hostOf(url: String?): String? {
    val raw = url?.trim().orEmpty()
    val afterScheme = raw.substringAfter("://", "")
    if (afterScheme.isEmpty()) return null
    val authority = afterScheme.substringBefore('/').substringBefore('?')
        .substringAfter('@')
    return authority.takeIf { it.isNotBlank() }
}

internal fun formUrlEncode(params: List<Pair<String, String>>): String =
    Parameters.build {
        for ((name, value) in params) append(name, value)
    }.formUrlEncode()
