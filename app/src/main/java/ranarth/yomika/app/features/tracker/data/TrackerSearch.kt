package ranarth.yomika.app.features.tracker.data

import java.text.Normalizer

/**
 * Fallback query planning for MyAnimeList tracker search, shared by every
 * plugin/source: plugin titles often differ from the official MAL title
 * (extra parenthetical aliases, punctuation, trailing descriptors), so a
 * full-title miss retries progressively simpler queries and finally the
 * author name from the Book Detail metadata. Pure logic, unit-tested;
 * [TrackerClient.searchWithFallback] executes the plan.
 */
object TrackerSearch {

    /** MAL rejects queries longer than 64 characters. */
    const val MAX_QUERY_LENGTH = 64

    /** Cap network attempts: exact + variants + author searches. */
    private const val MAX_TITLE_ATTEMPTS = 8
    private const val MAX_AUTHOR_ATTEMPTS = 2

    private val bracketed = Regex("""[\(\[【（][^)\]】）]*[)\]】）]""")
    private val bracketedContent = Regex("""[\(\[【（]([^)\]】）]+)[)\]】）]""")
    private val nonWord = Regex("""[^\p{L}\p{N}]+""")
    private val combiningMarks = Regex("""\p{Mn}+""")

    /** Lowercase, accent-folded, punctuation-free form for comparisons. */
    fun normalize(text: String): String {
        val folded = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(combiningMarks, "")
        return folded.lowercase().replace(nonWord, " ").trim()
            .replace(Regex("""\s+"""), " ")
    }

    private fun capQuery(query: String): String {
        val trimmed = query.trim().replace(Regex("""\s+"""), " ")
        if (trimmed.length <= MAX_QUERY_LENGTH) return trimmed
        val cut = trimmed.take(MAX_QUERY_LENGTH)
        return cut.substringBeforeLast(' ', cut).trim()
    }

    /**
     * Ordered title queries to try after [title] itself misses: bracketed
     * aliases first (plugins commonly append the official title in
     * parentheses, e.g. "… (Doom Breaker)"), then the title without
     * brackets/punctuation, then progressively fewer trailing words.
     * The exact title is not repeated.
     */
    fun titleFallbacks(title: String): List<String> {
        val exact = capQuery(title)
        val seen = mutableSetOf(normalize(exact))
        val out = mutableListOf<String>()
        fun add(candidate: String) {
            val capped = capQuery(candidate)
            if (capped.length < 3) return
            if (seen.add(normalize(capped))) out += capped
        }

        // Bracketed segments are often the official/alternate title.
        bracketedContent.findAll(title).forEach { add(it.groupValues[1]) }

        val withoutBrackets = title.replace(bracketed, " ")
        // Subtitle separators: keep the head before ":", " - ", "|", "/".
        val head = withoutBrackets.split(Regex("""\s*[:|/]\s*|\s+[-–—]\s+"""))
            .firstOrNull().orEmpty()
        add(head)
        add(withoutBrackets)

        // Progressively drop trailing words from the cleaned title.
        val words = normalize(head.ifBlank { withoutBrackets })
            .split(' ').filter { it.isNotBlank() }
        if (words.size > 2) {
            // Every length down to 2 for short titles; stride for long
            // ones so the attempt cap still reaches a short query.
            val lengths = (words.size - 1 downTo 2).toList()
            val picked = if (lengths.size <= MAX_TITLE_ATTEMPTS) {
                lengths
            } else {
                val stride = lengths.size.toDouble() / MAX_TITLE_ATTEMPTS
                (0 until MAX_TITLE_ATTEMPTS).map { lengths[(it * stride).toInt()] }
                    .distinct()
            }
            picked.forEach { add(words.take(it).joinToString(" ")) }
        }
        return out.take(MAX_TITLE_ATTEMPTS)
    }

    /**
     * Individual author names from Book Detail metadata, which plugins
     * format inconsistently ("A, B", "A / B", "A & B", role suffixes in
     * brackets). Blank/"Unknown" authors yield no fallback.
     */
    fun authorQueries(author: String): List<String> {
        val cleaned = author.replace(bracketed, " ").trim()
        if (cleaned.isBlank() || cleaned.equals("unknown", ignoreCase = true)) {
            return emptyList()
        }
        val seen = mutableSetOf<String>()
        return cleaned.split(Regex("""\s*[,;/&]\s*|\s+and\s+"""))
            .map { capQuery(it) }
            .filter { it.length >= 3 && !it.equals("unknown", ignoreCase = true) }
            .filter { seen.add(normalize(it)) }
            .take(MAX_AUTHOR_ATTEMPTS)
    }

    /**
     * Keeps only results actually credited to [author] (title search
     * can return unrelated hits for a name) and ranks them by title-token
     * overlap with the plugin [bookTitle], best candidate first.
     */
    fun authorCandidates(
        results: List<TrackSearchResult>,
        author: String,
        bookTitle: String,
    ): List<TrackSearchResult> {
        val authorTokens = normalize(author).split(' ')
            .filter { it.length >= 2 }.toSet()
        if (authorTokens.isEmpty()) return emptyList()
        val titleTokens = normalize(bookTitle).split(' ')
            .filter { it.length >= 2 }.toSet()
        return results
            .filter { result ->
                val credited = normalize(result.authors).split(' ').toSet()
                authorTokens.all { token ->
                    token in credited || credited.any { it.startsWith(token) }
                }
            }
            .sortedByDescending { result ->
                normalize(result.title).split(' ').count { it in titleTokens }
            }
    }

    /** Author-matching results first, original order otherwise preserved. */
    fun rankByAuthor(
        results: List<TrackSearchResult>,
        author: String,
    ): List<TrackSearchResult> {
        if (authorQueries(author).isEmpty()) return results
        val matching = authorCandidates(results, author, "")
        if (matching.isEmpty()) return results
        val matchingIds = matching.map { it.id }.toSet()
        return matching + results.filter { it.id !in matchingIds }
    }
}

/** Outcome of tracker search-with-fallback; [matchedQuery] is what hit. */
data class TrackerSearchOutcome(
    val results: List<TrackSearchResult>,
    val matchedQuery: String,
    val viaAuthor: Boolean = false,
)
