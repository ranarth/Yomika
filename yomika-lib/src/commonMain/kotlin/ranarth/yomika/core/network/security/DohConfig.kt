package ranarth.yomika.core.network.security

enum class DohProviderId {
    CleanBrowsing,
    OpenDns,
    NextDns,
    Cloudflare,
    Google,
    AdGuard,
    Off,
    Custom,
}

data class DohConfig(
    val provider: DohProviderId = DohProviderId.Cloudflare,
    val customUrl: String = "",
) {
    companion object {
        fun fromPersisted(provider: String?, customUrl: String?): DohConfig = DohConfig(
            provider = DohProviderId.entries.firstOrNull { it.name == provider }
                ?: DohProviderId.Cloudflare,
            customUrl = customUrl.orEmpty(),
        )
    }
}

fun normalizeDohUrl(raw: String): String? {
    val url = raw.trim()
    if (url.isEmpty() || url.any { it.isWhitespace() }) return null
    if (!url.startsWith("https://", ignoreCase = true)) return null
    val rest = url.substring("https://".length)
    if (rest.isEmpty() || '#' in rest) return null
    val authority = rest.substringBefore('/').substringBefore('?')
    if (authority.isEmpty() || '@' in authority) return null
    val hostPort = if (authority.startsWith("[")) {
        val end = authority.indexOf(']')
        if (end <= 1) return null
        val tail = authority.substring(end + 1)
        if (tail.isNotEmpty() && !tail.startsWith(":")) return null
        authority.substring(1, end) to tail.removePrefix(":")
    } else {
        authority.substringBefore(':') to authority.substringAfter(':', "")
    }
    val (host, port) = hostPort
    if (port.isNotEmpty() &&
        (port.length > 5 || port.any { !it.isDigit() } || port.toInt() !in 1..65535)
    ) {
        return null
    }
    if (!isValidDohHost(host)) return null
    return "https://" + rest
}

fun isValidDohUrl(raw: String): Boolean = normalizeDohUrl(raw) != null

private fun isValidDohHost(host: String): Boolean {
    if (host.isEmpty() || host.length > 253) return false
    if (':' in host) return SsrfAddressClassifier.parseIpv6(host.lowercase()) != null
    if (SsrfAddressClassifier.parseIpv4(host) != null) return true
    if ('.' !in host) return false
    return host.split('.').all { label ->
        label.isNotEmpty() && label.length <= 63 &&
            !label.startsWith('-') && !label.endsWith('-') &&
            label.all { it.isLetterOrDigit() || it == '-' }
    }
}
