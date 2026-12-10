package com.iptvplayer.core.data.logo

/**
 * Matches the image files of a logo pack to channels by name.
 *
 * Packs name their files after the channel ("BBC One HD.png", "ES: La 1.jpg"),
 * so both sides are normalised the same way: case, punctuation, a country
 * prefix, a bracketed tag and a quality suffix are dropped. A channel without a
 * confident match simply keeps its provider logo.
 */
object LogoPackMatcher {

    private val QUALITY = Regex("(?i)\\b(?:FHD|UHD|4K|HD|SD|1080p?|720p?|576p?|480p?)\\b")
    private val BRACKET_COUNTRY = Regex("^\\s*\\[[a-z]{2,3}\\]\\s*", RegexOption.IGNORE_CASE)
    private val COUNTRY_PREFIX = Regex("^[a-z]{2,3}\\s*[:\\-]\\s*")
    private val BRACKETS = Regex("[\\[\\](){}]")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val SPACES = Regex("\\s+")

    /** The comparable form of a channel or file name (extension already removed). */
    fun normalise(name: String): String {
        // The bracketed country tag has to go before the brackets themselves,
        // or "[ES] La 1" would keep "es" as part of the name.
        var value = BRACKET_COUNTRY.replace(name, " ")
        value = BRACKETS.replace(value, " ")
        value = QUALITY.replace(value, " ")
        value = value.lowercase()
        value = COUNTRY_PREFIX.replace(value, "")
        value = NON_ALNUM.replace(value, " ")
        return SPACES.replace(value.trim(), " ")
    }

    /**
     * Maps channel id to the logo file name that matches it.
     *
     * [logos] are file names without extension; when two files normalise to the
     * same name the alphabetically first one wins, so the result is stable.
     */
    fun match(logos: List<String>, channels: List<Pair<Long, String>>): Map<Long, String> {
        val byName = HashMap<String, String>()
        for (logo in logos.sorted()) byName.putIfAbsent(normalise(logo), logo)
        val result = LinkedHashMap<Long, String>()
        for ((id, name) in channels) {
            val key = normalise(name)
            if (key.isNotEmpty()) byName[key]?.let { result[id] = it }
        }
        return result
    }
}
