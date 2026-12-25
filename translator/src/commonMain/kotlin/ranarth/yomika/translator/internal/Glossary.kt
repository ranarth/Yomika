package ranarth.yomika.translator.internal

import ranarth.yomika.translator.GlossaryEntry
import ranarth.yomika.translator.PromptSpec
import ranarth.yomika.translator.TranslationUnit

/**
 * Glossary protection that works on every provider, LLM or not: each term
 * occurrence is masked with an opaque placeholder before the request and
 * restored to its keep-as-is/replacement text afterwards, so a title or
 * name inside a manga bubble or novel paragraph is never translated.
 * Longest terms mask first, so a full title wins over a word inside it.
 */
internal class GlossaryMasker(glossary: List<GlossaryEntry>) {
    // Dedupe by source (first wins), drop blanks, longest first.
    val entries: List<GlossaryEntry> = glossary
        .map { it.copy(source = it.source.trim(), target = it.target.trim()) }
        .filter { it.source.isNotEmpty() }
        .distinctBy { if (it.caseSensitive) "cs:" + it.source else it.source.lowercase() }
        .sortedByDescending { it.source.length }

    val isEmpty: Boolean get() = entries.isEmpty()

    private fun placeholder(index: Int): String = "ZXQGL${index}QXZ"

    fun mask(units: List<TranslationUnit>): List<TranslationUnit> {
        if (isEmpty) return units
        return units.map { unit ->
            var text = unit.text
            entries.forEachIndexed { index, entry ->
                text = text.replace(entry.source, placeholder(index), ignoreCase = !entry.caseSensitive)
            }
            if (text == unit.text) unit else unit.copy(text = text)
        }
    }

    fun restore(translations: Map<String, String>): Map<String, String> {
        if (isEmpty) return translations
        return translations.mapValues { (_, text) ->
            var restored = text
            entries.forEachIndexed { index, entry ->
                // Providers may lowercase or space out the placeholder.
                val pattern = Regex(
                    "ZXQ\\s*GL\\s*${index}\\s*QXZ",
                    RegexOption.IGNORE_CASE,
                )
                restored = pattern.replace(restored) { entry.replacement }
            }
            restored
        }
    }

    /** LLM instruction naming what each placeholder stands for. */
    fun promptWithGlossary(prompt: PromptSpec?): PromptSpec? {
        if (isEmpty) return prompt
        val lines = entries.mapIndexed { index, entry ->
            "- ${placeholder(index)} stands for \"${entry.replacement}\""
        }.joinToString("\n")
        val instruction = "Glossary: the placeholders below stand for fixed terms " +
            "(titles, names). Copy every placeholder into the translation exactly " +
            "as written, in the position where the term belongs; never translate, " +
            "expand, or drop a placeholder.\n$lines"
        val base = prompt?.text?.takeIf { it.isNotBlank() } ?: DEFAULT_PROMPT
        return PromptSpec(
            text = base + "\n\n" + instruction,
            version = prompt?.version.orEmpty(),
        )
    }

    /** Cache identity fragment; empty glossary keeps historical hashes. */
    fun identity(): String =
        entries.joinToString("\u0001") { "${it.source}\u0002${it.replacement}\u0002${it.caseSensitive}\u0002${it.note}" }
}
