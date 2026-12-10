package com.iptvplayer.core.common

/**
 * How a provider's series title is turned into a TMDB search, and how the
 * better result is chosen.
 *
 * Provider names carry their own decoration (`|ES|`, quality tags, a year in
 * brackets), and TMDB search notices. The cleaning here is deliberately
 * conservative: it strips only decorations, never words that belong to the
 * title.
 */
object TmdbQuery {

    private val leadingTag = Regex("""^\s*(?:\|[A-Z]{2,3}\||\[[A-Z]{2,3}\])\s*""", RegexOption.IGNORE_CASE)
    private val qualityTag = Regex(
        """\b(FHD|UHD|4K|HD|SD|HDR|HEVC|H\.?265|H\.?264|AVC|MULTI|VOSE|VOSTFR|LATINO|CASTELLANO|EN PRUEBAS)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val yearInBrackets = Regex("""[\(\[]\s*((?:19|20)\d{2})\s*[\)\]]""")
    private val votes = Regex("""\s*[\(\[]\s*\d+(?:\.\d+)?\s*[\)\]]\s*$""")
    private val separators = Regex("""\s+""")

    /** Title with the provider's decoration removed, for the search call. */
    fun clean(raw: String): String {
        var text = raw.replace(leadingTag, " ")
        text = yearInBrackets.replace(text, " ")
        text = qualityTag.replace(text, " ")
        text = votes.replace(text, " ")
        return text.replace(separators, " ").trim(' ', '-', '|', '.', '·')
    }

    /** Year found in the name, used to disambiguate remakes. */
    fun year(raw: String): Int? =
        yearInBrackets.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()

    /**
     * Picks the best TMDB result: exact normalised title first, then one that
     * starts with it, and never a result without a poster. Null when nothing
     * scores.
     */
    fun bestPoster(
        candidates: List<TmdbCandidate>,
        query: String,
        year: Int?,
    ): String? {
        val wanted = normalize(query)
        if (wanted.isEmpty()) return null
        val withArt = candidates.filter { !it.posterPath.isNullOrBlank() }
        if (withArt.isEmpty()) return null

        val scored = withArt.map { candidate ->
            val title = normalize(candidate.title)
            val score = when {
                title == wanted -> 4
                title.startsWith(wanted) || wanted.startsWith(title) -> 3
                title.contains(wanted) -> 2
                else -> 0
            } + if (year != null && candidate.year == year) 1 else 0
            candidate to score
        }
        val best = scored.maxByOrNull { it.second } ?: return null
        return if (best.second > 0) best.first.posterPath else null
    }

    fun posterUrl(posterPath: String): String =
        "https://image.tmdb.org/t/p/w500" + if (posterPath.startsWith("/")) posterPath else "/$posterPath"

    private fun normalize(value: String): String =
        value.lowercase()
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
            .replace(separators, " ")
}

/** The slice of one TMDB result this app uses. */
data class TmdbCandidate(
    val title: String,
    val year: Int?,
    val posterPath: String?,
)
