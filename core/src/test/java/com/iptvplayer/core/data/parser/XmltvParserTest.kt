package com.iptvplayer.core.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.LocalDateTime
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.GZIPOutputStream

class XmltvParserTest {

    private fun utc(text: String): Long = Instant.parse(text).toEpochMilli()

    private val windowStart = utc("2026-10-17T00:00:00Z")
    private val windowEnd = utc("2026-10-19T00:00:00Z")

    private fun parse(
        xml: String,
        languages: List<String> = emptyList(),
        bytes: ByteArray = xml.toByteArray(Charsets.UTF_8),
    ): Pair<List<XmltvProgramme>, XmltvStats> = parse(ByteArrayInputStream(bytes), languages)

    private fun parse(
        input: InputStream,
        languages: List<String> = emptyList(),
    ): Pair<List<XmltvProgramme>, XmltvStats> {
        val programmes = ArrayList<XmltvProgramme>()
        val stats = XmltvParser(preferredLanguages = languages)
            .parse(input, windowStart, windowEnd) { programmes += it }
        return programmes to stats
    }

    private fun document(vararg programmes: String): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<tv>\n")
        append("<channel id=\"one.news\"><display-name>One News</display-name></channel>\n")
        append("<channel id=\"two.music\"><display-name>Two Music</display-name></channel>\n")
        programmes.forEach { append(it).append('\n') }
        append("</tv>")
    }

    // ------------------------------------------------------------ timestamps

    @Test
    fun `parses timestamps with an offset`() {
        assertEquals(
            utc("2026-10-17T16:30:00Z"),
            XmltvParser.parseXmltvTime("20261017183000 +0200"),
        )
        assertEquals(
            utc("2026-10-17T16:30:00Z"),
            XmltvParser.parseXmltvTime("20261017183000+0200"),
        )
        assertEquals(
            utc("2026-10-17T23:30:00Z"),
            XmltvParser.parseXmltvTime("20261017183000 -0500"),
        )
    }

    @Test
    fun `parses timestamps without seconds or zone`() {
        assertEquals(
            utc("2026-10-17T18:30:00Z"),
            XmltvParser.parseXmltvTime("202610171830 +0000"),
        )
        assertEquals(
            utc("2026-10-17T18:30:00Z"),
            XmltvParser.parseXmltvTime("20261017183000Z"),
        )
        assertEquals(
            utc("2026-10-17T18:30:00Z"),
            XmltvParser.parseXmltvTime("20261017183000"),
        )
    }

    @Test
    fun `rejects garbage timestamps`() {
        assertEquals(0L, XmltvParser.parseXmltvTime(null))
        assertEquals(0L, XmltvParser.parseXmltvTime(""))
        assertEquals(0L, XmltvParser.parseXmltvTime("later"))
        assertEquals(0L, XmltvParser.parseXmltvTime("2026101718"))
        // Month 13 does not exist.
        assertEquals(0L, XmltvParser.parseXmltvTime("20261317183000 +0000"))
        // Out-of-range offset must not throw; it is unparseable.
        assertEquals(0L, XmltvParser.parseXmltvTime("20261017183000 +9999"))
    }

    @Test
    fun `fast timestamp parser matches the java time reference`() {
        fun reference(value: String): Long {
            val s = value.trimStart()
            var end = 0
            while (end < s.length && s[end].isDigit()) end++
            val digits = s.substring(0, end)
            if (digits.length < 12) return 0L
            val year = digits.substring(0, 4).toInt()
            val month = digits.substring(4, 6).toInt()
            val day = digits.substring(6, 8).toInt()
            val hour = digits.substring(8, 10).toInt()
            val minute = digits.substring(10, 12).toInt()
            val second = if (digits.length >= 14) digits.substring(12, 14).toInt() else 0
            var z = end
            while (z < s.length && s[z].isWhitespace()) z++
            return try {
                val offset = if (z >= s.length || s[z].equals('Z', ignoreCase = true)) {
                    ZoneOffset.UTC
                } else {
                    val sign = if (s[z] == '-') -1 else 1
                    var hours = 0
                    var minutes = 0
                    var seen = 0
                    var q = z + 1
                    while (q < s.length && s[q].isDigit() && seen < 4) {
                        if (seen < 2) hours = hours * 10 + (s[q] - '0') else minutes = minutes * 10 + (s[q] - '0')
                        seen++
                        q++
                    }
                    ZoneOffset.ofHoursMinutes(sign * hours, sign * minutes)
                }
                LocalDateTime.of(year, month, day, hour, minute, second).toInstant(offset).toEpochMilli()
            } catch (_: Exception) {
                0L
            }
        }

        val years = listOf(0, 1, 4, 100, 400, 1900, 2000, 2024, 2026, 9999)
        val zones = listOf("", "Z", " +0000", " +0200", "-0530", " +1800", " -1800", " +1900", " +0060", " garbage")
        for (year in years) {
            for (month in intArrayOf(1, 2, 4, 12, 13)) {
                for (day in intArrayOf(1, 28, 29, 30, 31, 32)) {
                    val base = "%04d%02d%02d123456".format(year, month, day)
                    for (zone in zones) {
                        val input = base + zone
                        val expected = reference(input)
                        assertEquals("input=$input", expected, XmltvParser.parseXmltvTime(input))
                    }
                }
            }
        }
        // Short (no seconds), leading spaces, extra digits and a fractional part.
        listOf(
            " 202610171830 +0000",
            "20261017183000 +02",
            "20261017183000123 +0200",
            "00000101000000 +0000",
        ).forEach { input ->
            assertEquals("input=$input", reference(input), XmltvParser.parseXmltvTime(input))
        }
    }

    // --------------------------------------------------------------- parsing

    @Test
    fun `emits programmes inside the window and counts the rest as skipped`() {
        val (programmes, stats) = parse(
            document(
                """
                <programme channel="one.news" start="20261017080000 +0000" stop="20261017090000 +0000">
                  <title>Morning news</title>
                  <desc>Headlines.</desc>
                  <category>News</category>
                  <icon src="http://logo/programme.png"/>
                  <episode-num system="xmltv_ns">3.4.</episode-num>
                  <rating system="MPAA"><value>PG</value></rating>
                  <new/>
                </programme>
                """.trimIndent(),
                // One day before the window.
                """
                <programme channel="one.news" start="20261015080000 +0000" stop="20261015090000 +0000">
                  <title>Yesterday</title>
                </programme>
                """.trimIndent(),
                // Ends before it starts.
                """
                <programme channel="two.music" start="20261017080000 +0000" stop="20261017070000 +0000">
                  <title>Backwards</title>
                </programme>
                """.trimIndent(),
                // No channel id.
                """
                <programme start="20261017080000 +0000" stop="20261017090000 +0000">
                  <title>Orphan</title>
                </programme>
                """.trimIndent(),
            ),
        )

        assertEquals(2, stats.channels)
        assertEquals(1, stats.programmes)
        assertEquals(3, stats.skipped)

        val programme = programmes.single()
        assertEquals("one.news", programme.channelId)
        assertEquals("Morning news", programme.title)
        assertEquals("Headlines.", programme.description)
        assertEquals("News", programme.category)
        assertEquals("http://logo/programme.png", programme.iconUrl)
        assertEquals("3.4.", programme.episodeNumber)
        assertEquals("PG", programme.rating)
        assertTrue(programme.isNew)
        assertEquals(utc("2026-10-17T08:00:00Z"), programme.startUtc)
        assertEquals(utc("2026-10-17T09:00:00Z"), programme.endUtc)
    }

    @Test
    fun `counts each channel element exactly once`() {
        val xml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<tv>\n")
            append("<channel id=\"one.news\"><display-name>One News</display-name></channel>\n")
            append("<channel id=\"two.music\"><display-name>Two Music</display-name></channel>\n")
            append(
                "<channel id=\"three.sport\"><display-name>Three Sport</display-name>" +
                    "<icon src=\"http://logo/three.png\"/></channel>\n",
            )
            append(
                "<programme channel=\"one.news\" start=\"20261017080000 +0000\" " +
                    "stop=\"20261017090000 +0000\"><title>Morning news</title></programme>\n",
            )
            append("</tv>")
        }

        val (programmes, stats) = parse(xml)

        assertEquals(3, stats.channels)
        assertEquals(1, stats.programmes)
        assertEquals(1, programmes.size)
    }

    @Test
    fun `picks the title in the preferred language`() {
        val xml = document(
            """
            <programme channel="one.news" start="20261017080000 +0000" stop="20261017090000 +0000">
              <title lang="es">Telediario</title>
              <title lang="en">Evening news</title>
              <desc lang="es">Titulares.</desc>
              <desc lang="en">Headlines.</desc>
            </programme>
            """.trimIndent(),
        )

        val (spanish, _) = parse(xml, languages = listOf("es"))
        assertEquals("Telediario", spanish.single().title)
        assertEquals("Titulares.", spanish.single().description)

        val (english, _) = parse(xml, languages = listOf("en"))
        assertEquals("Evening news", english.single().title)

        // No preference: an untagged title wins, and there is none here, so the
        // first one written is used.
        val (fallback, _) = parse(xml)
        assertEquals("Telediario", fallback.single().title)
    }

    @Test
    fun `matches regional language tags`() {
        val xml = document(
            """
            <programme channel="one.news" start="20261017080000 +0000" stop="20261017090000 +0000">
              <title lang="es-MX">Noticias</title>
              <title lang="en">News</title>
            </programme>
            """.trimIndent(),
        )

        val (programmes, _) = parse(xml, languages = listOf("es"))
        assertEquals("Noticias", programmes.single().title)
    }

    @Test
    fun `drops programmes without a title`() {
        val (programmes, stats) = parse(
            document(
                """
                <programme channel="one.news" start="20261017080000 +0000" stop="20261017090000 +0000">
                  <desc>No title at all.</desc>
                </programme>
                """.trimIndent(),
            ),
        )

        assertTrue(programmes.isEmpty())
        assertEquals(1, stats.skipped)
    }

    @Test
    fun `reads gzipped guides`() {
        val xml = document(
            """
            <programme channel="two.music" start="20261017080000 +0000" stop="20261017090000 +0000">
              <title>Compressed</title>
            </programme>
            """.trimIndent(),
        )
        val compressed = ByteArrayOutputStream().also { buffer ->
            GZIPOutputStream(buffer).use { it.write(xml.toByteArray(Charsets.UTF_8)) }
        }.toByteArray()

        val (programmes, _) = parse(xml, bytes = compressed)
        assertEquals("Compressed", programmes.single().title)
    }

    @Test
    fun `skips a utf-8 bom`() {
        val xml = document(
            """
            <programme channel="two.music" start="20261017080000 +0000" stop="20261017090000 +0000">
              <title>Bom</title>
            </programme>
            """.trimIndent(),
        )
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val (programmes, _) = parse(xml, bytes = bom + xml.toByteArray(Charsets.UTF_8))

        assertEquals("Bom", programmes.single().title)
    }

    @Test
    fun `keeps subtitles and reports missing optionals as null`() {
        val (programmes, _) = parse(
            document(
                """
                <programme channel="two.music" start="20261017080000 +0000" stop="20261017090000 +0000">
                  <title>Concert</title>
                  <sub-title>Live from Madrid</sub-title>
                </programme>
                """.trimIndent(),
            ),
        )

        val programme = programmes.single()
        assertEquals("Live from Madrid", programme.subtitle)
        assertNull(programme.description)
        assertNull(programme.category)
        assertNull(programme.rating)
        assertNull(programme.episodeNumber)
        assertNull(programme.iconUrl)
        assertTrue(!programme.isNew)
    }

    @Test
    fun `reads a gzipped guide from a stream that returns one byte per read`() {
        val xml = document(
            """
            <programme channel="two.music" start="20261017080000 +0000" stop="20261017090000 +0000">
              <title>Compressed</title>
            </programme>
            """.trimIndent(),
        )
        val compressed = ByteArrayOutputStream().also { buffer ->
            GZIPOutputStream(buffer).use { it.write(xml.toByteArray(Charsets.UTF_8)) }
        }.toByteArray()

        val (programmes, _) = parse(TrickleStream(compressed, caps = listOf(1)))
        assertEquals("Compressed", programmes.single().title)
    }

    @Test
    fun `skips the bom when reads are split across calls`() {
        val xml = document(
            """
            <programme channel="two.music" start="20261017080000 +0000" stop="20261017090000 +0000">
              <title>Bom</title>
            </programme>
            """.trimIndent(),
        )
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        // The first read delivers the whole BOM, later reads a single byte: the
        // pushback of a partially read BOM must not corrupt the stream.
        val (programmes, _) = parse(
            TrickleStream(bom + xml.toByteArray(Charsets.UTF_8), caps = listOf(3, 1)),
        )

        assertEquals("Bom", programmes.single().title)
    }

    /** A stream whose reads return at most the next entry of [caps], like a slow socket. */
    private class TrickleStream(private val data: ByteArray, private val caps: List<Int>) : InputStream() {
        private var position = 0
        private var calls = 0

        override fun read(): Int = if (position < data.size) data[position++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (position >= data.size) return -1
            val cap = caps.getOrElse(calls) { caps.lastOrNull() ?: len }
            calls++
            val count = minOf(len, cap, data.size - position)
            data.copyInto(b, off, position, position + count)
            position += count
            return count
        }
    }
}
