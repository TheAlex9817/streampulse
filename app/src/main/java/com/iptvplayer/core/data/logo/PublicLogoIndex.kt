package com.iptvplayer.core.data.logo

import android.content.Context
import android.util.Log
import java.text.Normalizer
import java.util.concurrent.atomic.AtomicReference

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

    private val index = AtomicReference<Index?>(null)
    private val loading = AtomicReference(false)

    /** Loads the asset once. Safe to call repeatedly; later calls are cheap. */
    fun ensureLoaded(context: Context) {
        if (index.get() != null) return
        if (!loading.compareAndSet(false, true)) return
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
            index.set(Index(byCountry, global))
        } catch (e: Exception) {
            Log.w(TAG, "Could not load the public logo index", e)
        } finally {
            loading.set(false)
        }
    }

    /** Logo for a channel name, or null when the index has no confident match. */
    fun resolve(name: String?): String? {
        val current = index.get() ?: return null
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
            if (v.replace(" ", "").length >= 5 && v.split(' ').size >= 2) {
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

    internal fun normalize(name: String): String {
        var s = stripAccents(name).lowercase()
        s = countryPrefix.replace(s, " ")
        s = leadingCountry.replace(s, " ")
        s = brackets.replace(s, " ")
        s = s.replace("+", " plus ")
        s = standaloneM.replace(s, " movistar ")
        s = nonAlnum.replace(s, " ")
        val tokens = s.split(' ')
            .filter { it.isNotBlank() && it !in quality && it !in stop }
            .toMutableList()
        val edge = setOf("tv", "channel", "canal")
        while (tokens.isNotEmpty() && tokens.last() in edge) tokens.removeAt(tokens.lastIndex)
        while (tokens.isNotEmpty() && tokens.first() in edge) tokens.removeAt(0)
        return tokens.joinToString(" ")
    }

    internal fun variants(name: String): List<String> {
        val base = normalize(name)
        if (base.isBlank()) return emptyList()
        val compact = base.replace(" ", "")
        return if (compact == base) listOf(base) else listOf(base, compact)
    }

    internal fun countryOf(name: String): String? =
        countryPrefix.find(name)?.groupValues?.getOrNull(1)?.lowercase()

    private fun stripAccents(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD).replace(Regex("""\p{Mn}+"""), "")
}
