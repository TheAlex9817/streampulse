package com.iptvplayer.core.data.parser

import com.iptvplayer.core.common.bestEffort
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory

data class XmltvProgramme(
    val channelId: String,
    val title: String,
    val subtitle: String? = null,
    val description: String? = null,
    val startUtc: Long,
    val endUtc: Long,
    val category: String? = null,
    val rating: String? = null,
    val episodeNumber: String? = null,
    val iconUrl: String? = null,
    val isNew: Boolean = false,
)

data class XmltvStats(
    val channels: Int,
    val programmes: Int,
    val skipped: Int,
)

/**
 * Streaming XMLTV parser built on SAX.
 *
 * SAX is used on purpose: guides frequently weigh 50-200 MB and building a DOM
 * would blow up the heap on a TV box. Programmes outside the requested window
 * (and those with unparseable times) are counted and dropped.
 *
 * @param preferredLanguages language codes used to choose between the several
 * `<title lang="...">` variants a programme can carry.
 */
class XmltvParser(
    private val preferredLanguages: List<String> = emptyList(),
) {

    fun parse(
        input: InputStream,
        windowStartUtc: Long,
        windowEndUtc: Long,
        onProgramme: (XmltvProgramme) -> Unit,
    ): XmltvStats {
        val handler = ProgrammeHandler(
            windowStartUtc = windowStartUtc,
            windowEndUtc = windowEndUtc,
            preferredLanguages = preferredLanguages,
            onProgramme = onProgramme,
        )
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
        }
        val parser = factory.newSAXParser()
        // Guides are third-party files: no external entities, no DTD fetching.
        val reader = parser.xmlReader
        bestEffort { reader.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        bestEffort { reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        bestEffort { reader.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }

        parser.parse(InputSource(openXmlStream(input)), handler)
        return handler.stats()
    }

    /** Skips a UTF-8 BOM and transparently un-gzips `.xml.gz` guides. */
    private fun openXmlStream(input: InputStream): InputStream {
        val buffered = if (input is BufferedInputStream) input else BufferedInputStream(input, 1 shl 16)
        buffered.mark(4)
        val head = ByteArray(4)
        val read = buffered.readFully(head)
        buffered.reset()
        if (read >= 2 && head[0] == 0x1F.toByte() && head[1] == 0x8B.toByte()) {
            return GZIPInputStream(buffered, 1 shl 16)
        }
        if (read >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()) {
            // The BOM is back at the front of the stream after the reset; drop it.
            buffered.skip(3)
        }
        return buffered
    }

    private class ProgrammeHandler(
        private val windowStartUtc: Long,
        private val windowEndUtc: Long,
        private val preferredLanguages: List<String>,
        private val onProgramme: (XmltvProgramme) -> Unit,
    ) : DefaultHandler() {

        private var channelCount = 0
        private var programmeCount = 0
        private var skippedCount = 0

        private var inProgramme = false
        private var skipped = false
        private var channelId: String? = null
        private var startUtc = 0L
        private var endUtc = 0L
        private var iconUrl: String? = null
        private var isNew = false
        private var category: String? = null
        private var episodeNumber: String? = null
        private var inRating = false
        private val ratings = LinkedHashMap<String, String>()
        private val titles = LinkedHashMap<String, String>()
        private val subtitles = LinkedHashMap<String, String>()
        private val descriptions = LinkedHashMap<String, String>()

        private val text = StringBuilder()
        private var leaf: String? = null
        private var leafLanguage: String = ""

        fun stats() = XmltvStats(
            channels = channelCount,
            programmes = programmeCount,
            skipped = skippedCount,
        )

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            if (qName == "channel") {
                channelCount++
                return
            }
            if (qName == "programme") {
                resetProgramme()
                inProgramme = true
                channelId = attributes.getValue("channel")
                startUtc = parseXmltvTime(attributes.getValue("start"))
                endUtc = parseXmltvTime(attributes.getValue("stop"))
                skipped = channelId.isNullOrBlank() ||
                    startUtc <= 0L ||
                    endUtc <= startUtc ||
                    endUtc < windowStartUtc ||
                    startUtc > windowEndUtc
                return
            }
            if (!inProgramme || skipped) return

            when (qName) {
                "title", "sub-title", "desc", "category", "episode-num" -> {
                    leaf = qName
                    leafLanguage = attributes.getValue("lang")?.lowercase().orEmpty()
                    text.setLength(0)
                }

                "icon" -> iconUrl = attributes.getValue("src")

                "rating" -> {
                    inRating = true
                    leafLanguage = attributes.getValue("lang")?.lowercase().orEmpty()
                    text.setLength(0)
                }

                "value" -> if (inRating) {
                    leaf = RATING_LEAF
                    text.setLength(0)
                }

                "new" -> isNew = true
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (!inProgramme || skipped || leaf == null) return
            if (length > 0) text.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (qName) {
                "value" -> if (leaf == RATING_LEAF) {
                    storeRating()
                }

                "rating" -> inRating = false

                "title" -> store(titles, "title")
                "sub-title" -> store(subtitles, "sub-title")
                "desc" -> store(descriptions, "desc")

                "category" -> if (leaf == "category") {
                    val value = takeText()
                    if (value.isNotEmpty() && category == null) category = value
                }

                "episode-num" -> if (leaf == "episode-num") {
                    val value = takeText()
                    if (value.isNotEmpty() && episodeNumber == null) episodeNumber = value
                }

                "programme" -> if (inProgramme) {
                    emit()
                    inProgramme = false
                    resetProgramme()
                }
            }
        }

        private fun store(target: LinkedHashMap<String, String>, element: String) {
            if (leaf != element) return
            val value = takeText()
            if (value.isNotEmpty()) target.putIfAbsent(leafLanguage, value)
        }

        private fun storeRating() {
            val value = takeText()
            if (value.isNotEmpty()) ratings.putIfAbsent(leafLanguage, value)
        }

        private fun takeText(): String {
            val value = text.toString().trim()
            leaf = null
            text.setLength(0)
            return value
        }

        private fun emit() {
            if (skipped) {
                skippedCount++
                return
            }
            val id = channelId
            val title = pick(titles)
            if (id.isNullOrBlank() || title.isNullOrBlank()) {
                skippedCount++
                return
            }
            programmeCount++
            onProgramme(
                XmltvProgramme(
                    channelId = id,
                    title = title,
                    subtitle = pick(subtitles),
                    description = pick(descriptions),
                    startUtc = startUtc,
                    endUtc = endUtc,
                    category = category,
                    rating = ratings.values.firstOrNull(),
                    episodeNumber = episodeNumber,
                    iconUrl = iconUrl,
                    isNew = isNew,
                ),
            )
        }

        private fun resetProgramme() {
            skipped = false
            channelId = null
            startUtc = 0L
            endUtc = 0L
            iconUrl = null
            isNew = false
            category = null
            episodeNumber = null
            inRating = false
            ratings.clear()
            titles.clear()
            subtitles.clear()
            descriptions.clear()
            leaf = null
            leafLanguage = ""
            text.setLength(0)
        }

        private fun pick(values: Map<String, String>): String? {
            if (values.isEmpty()) return null
            for (language in preferredLanguages) {
                values[language]?.let { return it }
                values.entries
                    .firstOrNull { it.key.startsWith(language) && it.key.length <= language.length + 3 }
                    ?.let { return it.value }
            }
            values[""]?.let { return it }
            return values.values.first()
        }

        private companion object {
            const val RATING_LEAF = "rating-value"
        }
    }

    companion object {
        /**
         * Parses XMLTV timestamps (`20261017183000 +0200`, `202610171830 +0200`,
         * `20261017183000Z`, or without an offset). Returns 0 when unparseable.
         */
        fun parseXmltvTime(value: String?): Long {
            if (value.isNullOrBlank()) return 0L
            val s = value
            var start = 0
            while (start < s.length && s[start] == ' ') start++
            var end = start
            while (end < s.length && s[end].isDigit()) end++
            val digitCount = end - start
            if (digitCount < 12) return 0L

            // yyyyMMddHHmm[ss], read straight from the string: this runs twice
            // per programme, so it avoids substring and java.time allocations.
            var year = 0
            var month = 0
            var day = 0
            var hour = 0
            var minute = 0
            var second = 0
            var field = 0
            var acc = 0
            var count = 0
            var width = 4
            val limit = start + minOf(digitCount, 14)
            for (k in start until limit) {
                acc = acc * 10 + (s[k] - '0')
                count++
                if (count == width) {
                    when (field) {
                        0 -> year = acc
                        1 -> month = acc
                        2 -> day = acc
                        3 -> hour = acc
                        4 -> minute = acc
                        else -> second = acc
                    }
                    field++
                    acc = 0
                    count = 0
                    width = 2
                }
            }

            if (month !in 1..12 || day !in 1..daysInMonth(year, month)) return 0L
            if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return 0L

            var z = end
            while (z < s.length && s[z].isWhitespace()) z++
            var offsetSeconds = 0
            if (z < s.length && !s[z].equals('Z', ignoreCase = true)) {
                val sign = if (s[z] == '-') -1 else 1
                var hours = 0
                var minutes = 0
                var seen = 0
                var q = z + 1
                while (q < s.length && s[q].isDigit() && seen < 4) {
                    if (seen < 2) {
                        hours = hours * 10 + (s[q] - '0')
                    } else {
                        minutes = minutes * 10 + (s[q] - '0')
                    }
                    seen++
                    q++
                }
                if (hours > 18 || minutes > 59 || (hours == 18 && minutes != 0)) return 0L
                offsetSeconds = sign * (hours * 3600 + minutes * 60)
            }

            val epochDay = daysFromCivil(year, month, day)
            val localSeconds = epochDay * 86_400L + hour * 3600L + minute * 60L + second
            return (localSeconds - offsetSeconds) * 1000L
        }

        private fun daysInMonth(year: Int, month: Int): Int = when (month) {
            2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }

        /** Days since 1970-01-01 in the proleptic Gregorian calendar. */
        private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
            val y = if (month <= 2) year - 1 else year
            val era = (if (y >= 0) y else y - 399) / 400
            val yoe = y - era * 400
            val mp = if (month > 2) month - 3 else month + 9
            val doy = (153 * mp + 2) / 5 + day - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * 146_097L + doe - 719_468L
        }
    }
}
