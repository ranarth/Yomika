package ranarth.yomika.translator.internal

import ranarth.yomika.translator.ProviderId
import ranarth.yomika.translator.TranslationError
import ranarth.yomika.translator.TranslationFailure
import ranarth.yomika.translator.TranslationUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private sealed interface PathToken {
    data class Field(val name: String) : PathToken
    data class Index(val index: Int) : PathToken
    data object Wildcard : PathToken
}

/**
 * Parses a response path such as `choices[0].message.content`, `[0].text`
 * or `data[*].translation`.
 */
private fun parseResponsePath(path: String): List<PathToken> {
    val tokens = mutableListOf<PathToken>()
    var i = 0
    while (i < path.length) {
        when (path[i]) {
            '.' -> i++
            '[' -> {
                val close = path.indexOf(']', i)
                require(close > i) { "unclosed '[' in response path" }
                val inside = path.substring(i + 1, close).trim()
                tokens += if (inside == "*") {
                    PathToken.Wildcard
                } else {
                    PathToken.Index(
                        inside.toIntOrNull()
                            ?: throw IllegalArgumentException(
                                "invalid index '[$inside]' in response path",
                            ),
                    )
                }
                i = close + 1
            }
            else -> {
                var end = i
                while (end < path.length && path[end] != '.' && path[end] != '[') end++
                val name = path.substring(i, end).trim()
                if (name.isNotEmpty()) tokens += PathToken.Field(name)
                i = end
            }
        }
    }
    return tokens
}

/**
 * Extracts the translations for [units] from a JSON [body] by following
 * [responsePath] (Tsundoku-style). An array at the path aligns by index and
 * its length must match the units sent. A single string is parsed as a
 * translations JSON / numbered list (LLM-style answers); for a single unit
 * a plain string is taken as-is. Nothing is silently replicated.
 */
internal fun extractResponsePathTranslations(
    body: String,
    responsePath: String,
    units: List<TranslationUnit>,
    provider: ProviderId,
): Map<String, String> {
    val path = responsePath.trim()
    val root = try {
        Json.parseToJsonElement(body)
    } catch (_: Throwable) {
        throw invalidResponse(provider, "response is not JSON", body)
    }
    val tokens = try {
        parseResponsePath(path)
    } catch (e: IllegalArgumentException) {
        throw invalidResponse(provider, e.message ?: "invalid response path", body)
    }

    var current = listOf(root)
    for (token in tokens) {
        val next = mutableListOf<JsonElement>()
        for (element in current) {
            when (token) {
                is PathToken.Field -> {
                    val obj = element as? JsonObject
                        ?: throw invalidResponse(provider, "response path '$path' not found", body)
                    next += obj[token.name]
                        ?: throw invalidResponse(provider, "response path '$path' not found", body)
                }
                is PathToken.Index -> {
                    val array = element as? JsonArray
                        ?: throw invalidResponse(provider, "response path '$path' is not an array", body)
                    next += array.getOrNull(token.index)
                        ?: throw invalidResponse(provider, "response path '$path' index out of range", body)
                }
                PathToken.Wildcard -> {
                    val array = element as? JsonArray
                        ?: throw invalidResponse(provider, "response path '$path' is not an array", body)
                    next.addAll(array)
                }
            }
        }
        current = next
    }

    val items = if (current.size == 1 && current.single() is JsonArray) {
        (current.single() as JsonArray).toList()
    } else {
        current
    }

    if (items.size == 1) {
        val single = items.single()
        // An object holding a translations array, or a string holding the
        // usual LLM answer, goes through the standard parser.
        val text = elementText(single)
        if (text != null) {
            return try {
                parseTranslations(text, units, provider)
            } catch (e: TranslationFailure) {
                if (units.size == 1 && text.isNotBlank()) {
                    mapOf(units.single().id to text.trim())
                } else {
                    throw invalidResponse(
                        provider,
                        "response path '$path' did not contain ${units.size} translations",
                        body,
                    )
                }
            }
        }
        if (single is JsonObject && single["translations"] is JsonArray) {
            return parseTranslations(single.toString(), units, provider)
        }
        throw invalidResponse(provider, "unexpected response format at '$path'", body)
    }
    if (items.size != units.size) {
        throw invalidResponse(
            provider,
            "response path returned ${items.size} texts for ${units.size} units",
            body,
        )
    }
    return units.mapIndexed { index, unit ->
        unit.id to (elementText(items[index])
            ?: throw invalidResponse(provider, "unexpected response format at '$path'", body))
    }.toMap()
}

/** String content of an element; numbers/booleans/blank do not count. */
private fun elementText(element: JsonElement): String? = when (element) {
    is JsonPrimitive -> if (element.isString) {
        element.content.takeIf { it.isNotBlank() }
    } else {
        null
    }
    is JsonObject -> listOf("text", "translatedText", "translation")
        .firstNotNullOfOrNull { field ->
            (element[field] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.takeIf { it.isNotBlank() }
        }
    else -> null
}

private fun invalidResponse(
    provider: ProviderId,
    message: String,
    body: String,
): TranslationFailure {
    val excerpt = failureDetail(body)
    return TranslationFailure(
        TranslationError.InvalidResponse(
            provider,
            if (excerpt.isBlank()) message else "$message: $excerpt",
        ),
    )
}
