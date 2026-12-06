package com.iptvplayer.core.data.logo

import android.content.Context
import android.util.Log
import java.text.Normalizer


/**
 * Offline index of public channel logos (built from the iptv-org project and
 * shipped as an asset).
 *
 * Provider panels publish a lot of dead artwork URLs. When a channel has no
 * usable logo of its own, this index resolves one by channel name, so the list
 * shows the real channel identity instead of a generic placeholder.
 *
 * The lookup is deliberately conservative: an exact normalized name match in
 * the same country wins, and a country-less match is accepted only for names
 * specific enough (two words, at least five characters) to avoid mapping
 * "Canal 1" to a random channel.
 */
object PublicLogoIndex {

    private const val ASSET = "public_channel_logos.tsv"
    private const val TAG = "PublicLogoIndex"

    private data class Index(
        val byCountry: Map<String, String>,
        val global: Map<String, String>,
    )

    @Volatile
    private var index: Index? = null
    private val lock = Any()

    /** Loads the asset once. Safe to call repeatedly and from any thread; later calls are cheap. */
    fun ensureLoaded(context: Context) {
        if (index != null) return
        synchronized(lock) {
            if (index != null) return
            try {
                val byCountry = HashMap<String, String>(90_000)
                val global = HashMap<String, String>(60_000)
                context.applicationContext.assets.open(ASSET).bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (line.isEmpty()) continue
                        val first = line.indexOf('\t')
                        if (first <= 0) continue
                        val second = line.indexOf('\t', first + 1)
                        if (second <= first) continue
                        val key = line.substring(0, first)
                        val country = line.substring(first + 1, second)
                        val url = line.substring(second + 1)
                        if (country.isEmpty()) continue
                        byCountry["$country|$key"] = url
                        global.putIfAbsent(key, url)
                    }
                }
                index = Index(byCountry, global)
            } catch (e: Exception) {
                Log.w(TAG, "Could not load the public logo index", e)
            }
        }
    }

    /** Logo for a channel name, or null when the index has no confident match. */
    fun resolve(name: String?): String? {
        val current = index ?: return null
        return resolveIn(name, current.byCountry, current.global)
    }

    internal fun resolveIn(
        name: String?,
        byCountry: Map<String, String>,
        global: Map<String, String>,
    ): String? {
        if (name.isNullOrBlank()) return null
        val country = countryOf(name)
        val variants = variants(name)
        if (country != null) {
            for (v in variants) {
                byCountry["$country|$v"]?.let { return it }
            }
        }
        for (v in variants) {
            val specific = (v.split(' ').size >= 2 && v.replace(" ", "").length >= 5) ||
                (v.split(' ').size == 1 && v.length >= 6)
            if (specific) {
                global[v]?.let { return it }
            }
        }
        return null
    }

    // --- normalization (kept in sync with the asset generator)
    private val quality = setOf(
        "hd", "fhd", "uhd", "sd", "hdr", "hevc", "4k", "8k", "1080", "720", "540",
        "360", "hq", "lq", "raw", "backup", "pruebas", "test", "plus",
    )
    private val stop = setOf("de", "del", "la", "el", "los", "las", "y", "and", "the", "of", "por", "para", "en", "a")
    private val countryPrefix = Regex("""^\s*[|\[]\s*([a-z]{2})\s*[|\]]""", RegexOption.IGNORE_CASE)
    private val leadingCountry = Regex("""^\s*[a-z]{2}\s*[-:]\s+""", RegexOption.IGNORE_CASE)
    private val brackets = Regex("""\([^)]*\)|\[[^\]]*]""")
    private val standaloneM = Regex("""\bm\b""")
    private val nonAlnum = Regex("""[^a-z0-9]+""")
    private val prefixQuality = Regex("""\b(hd|fhd|uhd|sd|local)\b""")
    private val whitespace = Regex("""\s+""")
    private val accents = Regex("""\p{Mn}+""")

    /** Country words the provider puts before a `|` (same list as the generator). */
    private val countryNames = mapOf(
        "uruguay" to "uy", "chile" to "cl", "argentina" to "ar", "mexico" to "mx",
        "colombia" to "co", "peru" to "pe", "bolivia" to "bo", "ecuador" to "ec",
        "venezuela" to "ve", "paraguay" to "py", "panama" to "pa", "costa rica" to "cr",
        "guatemala" to "gt", "honduras" to "hn", "el salvador" to "sv", "nicaragua" to "ni",
        "cuba" to "cu", "puerto rico" to "pr", "republica dominicana" to "do",
        "republica domin" to "do", "espana" to "es", "brasil" to "br", "usa" to "us",
        "us" to "us", "canada" to "ca", "uk" to "uk", "france" to "fr", "italia" to "it",
        "germany" to "de", "portugal" to "pt", "netherlands" to "nl", "belgium" to "be",
        "australia" to "au", "au" to "au", "japan" to "jp", "china" to "cn", "india" to "in",
        "saudi arabia" to "sa", "sa" to "sa", "egypt" to "eg", "eg" to "eg", "iraq" to "iq",
        "iq" to "iq", "iran" to "ir", "israel" to "il", "lebanon" to "lb", "lb" to "lb",
        "algeria" to "dz", "dz" to "dz", "syria" to "sy", "sy" to "sy", "yemen" to "ye",
        "ye" to "ye", "morocco" to "ma", "tunisia" to "tn", "zimbabwe" to "zw",
    )

    internal fun normalize(name: String): String {
        var s = stripAccents(name).lowercase()
        s = countryPrefix.replace(s, " ")
        s = leadingCountry.replace(s, " ")
        s = brackets.replace(s, " ")
        s = s.replace("+", " plus ")
        s = standaloneM.replace(s, " movistar ")
        s = nonAlnum.replace(s, " ")
        val edge = setOf("tv", "channel", "canal")
        return s.split(' ')
            .filter { it.isNotBlank() && it !in quality && it !in stop && it !in edge }
            .joinToString(" ")
    }

    internal fun variants(name: String): List<String> {
        val keys = linkedSetOf(normalize(name))
        val parts = name.split('|').map { it.trim() }.filter { it.isNotBlank() }
        if (parts.isNotEmpty()) {
            keys.add(normalize(parts.first()))
            keys.add(normalize(parts.last()))
        }
        for (key in keys.toList()) {
            dropTrailingCountry(key)?.let { keys.add(it) }
        }
        val out = LinkedHashSet<String>()
        for (key in keys) {
            if (key.isBlank()) continue
            out.add(key)
            out.add(key.replace(" ", ""))
        }
        return out.toList()
    }

    private fun dropTrailingCountry(key: String): String? {
        val tokens = key.split(' ')
        val last = tokens.lastOrNull()
        if (tokens.size > 1 && last != null && last.length > 2 && last in countryNames) {
            return tokens.dropLast(1).joinToString(" ")
        }
        return null
    }

    internal fun countryOf(name: String): String? {
        countryPrefix.find(name)?.groupValues?.getOrNull(1)?.let { return it.lowercase() }
        val parts = name.split('|').map { it.trim() }.filter { it.isNotBlank() }
        val candidates = listOfNotNull(parts.firstOrNull(), parts.lastOrNull())
        for (part in candidates) {
            val cleaned = stripAccents(part).lowercase()
                .let { prefixQuality.replace(it, " ") }
                .trim()
                .replace(whitespace, " ")
            countryNames[cleaned]?.let { return it }
        }
        return null
    }

    private fun stripAccents(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD).replace(accents, "")
}
