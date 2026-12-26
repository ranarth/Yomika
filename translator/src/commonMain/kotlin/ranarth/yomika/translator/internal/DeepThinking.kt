package ranarth.yomika.translator.internal

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Normalized Deep Thinking effort, or null when off/invalid. */
internal fun normalizedEffort(raw: String?): String? =
    raw?.trim()?.lowercase()?.takeIf { it in setOf("low", "medium", "high") }

/** Thinking token budget for budget-based providers (Gemini 2.5, Anthropic). */
internal fun thinkingBudget(effort: String): Int = when (effort) {
    "low" -> 1_024
    "high" -> 8_192
    else -> 4_096
}

/** Parses Translation Tuning extraBody; null when blank or not a JSON object. */
internal fun parseExtraBody(raw: String?): JsonObject? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    return runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
}
