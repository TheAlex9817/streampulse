package com.iptvplayer.core.data.parser

import com.iptvplayer.core.data.model.StreamKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class M3uParserTest {

    private val parser = M3uParser()

    private fun parse(content: String): List<M3uEntry> =
        parse(content.toByteArray(Charsets.UTF_8))

    private fun parse(content: ByteArray): List<M3uEntry> =
        parse(ByteArrayInputStream(content))

    private fun parse(input: InputStream): List<M3uEntry> {
        val entries = ArrayList<M3uEntry>()
        parser.parse(input) { entries += it }
        return entries
    }

    private fun parseWithHeader(content: String): Pair<M3uHeader, List<M3uEntry>> {
        val entries = ArrayList<M3uEntry>()
        val header = parser.parse(ByteArrayInputStream(content.toByteArray(Charsets.UTF_8))) {
            entries += it
        }
        return header to entries
    }

    @Test
    fun `reads the epg url from the header even when the url has a colon`() {
        val (header, _) = parseWithHeader(
            """
            #EXTM3U url-tvg="http://127.0.0.1:8000/guide.xml" user-agent="FixtureAgent/1.0"
            #EXTINF:-1,Channel
            http://127.0.0.1:8000/stream.ts
            """.trimIndent(),
        )

        assertEquals(listOf("http://127.0.0.1:8000/guide.xml"), header.epgUrls)
        assertEquals("FixtureAgent/1.0", header.userAgent)
    }

    @Test
    fun `reads several epg urls separated by commas`() {
        val (header, _) = parseWithHeader(
            """
            #EXTM3U x-tvg-url="http://a.example/epg.xml.gz,http://b.example/epg.xml"
            """.trimIndent(),
        )

        assertEquals(listOf("http://a.example/epg.xml.gz", "http://b.example/epg.xml"), header.epgUrls)
    }

    @Test
    fun `keeps the playlist order and reads every attribute`() {
        val entries = parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="one.news" tvg-name="One News" tvg-logo="http://logo/1.png" tvg-chno="7" group-title="News",One News HD
            http://host/one.ts
            #EXTINF:-1 tvg-id="two.music" group-title="Music",Two, Music
            http://host/two.ts
            """.trimIndent(),
        )

        assertEquals(2, entries.size)

        val first = entries[0]
        assertEquals("One News HD", first.name)
        assertEquals("one.news", first.tvgId)
        assertEquals("One News", first.tvgName)
        assertEquals("http://logo/1.png", first.logoUrl)
        assertEquals("News", first.group)
        assertEquals(7, first.channelNumber)
        assertEquals(StreamKind.LIVE, first.kind)

        // The comma inside the display name must not be taken as a separator.
        assertEquals("Two, Music", entries[1].name)
    }

    @Test
    fun `EXTGRP and EXTVLCOPT apply to the entry that follows`() {
        val entries = parse(
            """
            #EXTM3U
            #EXTGRP:Docs
            #EXTINF:-1 tvg-id="doc",Documentary
            #EXTVLCOPT:http-referrer=http://host/
            #EXTVLCOPT:http-user-agent=VLC/3.0
            http://host/doc.ts
            """.trimIndent(),
        )

        assertEquals(1, entries.size)
        assertEquals("Docs", entries[0].group)
        assertEquals("http://host/", entries[0].referrer)
        assertEquals("VLC/3.0", entries[0].userAgent)
    }

    @Test
    fun `group-title wins over a bare EXTGRP line`() {
        val entries = parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Sport",Match
            http://host/match.ts
            """.trimIndent(),
        )

        assertEquals("Sport", entries[0].group)
    }

    @Test
    fun `classifies xtream style urls by path`() {
        assertEquals(StreamKind.LIVE, M3uParser.classifyKind("http://host:8080/user/pass/1234"))
        assertEquals(
            StreamKind.MOVIE,
            M3uParser.classifyKind("http://host/movie/user/pass/55.mp4"),
        )
        assertEquals(
            StreamKind.SERIES,
            M3uParser.classifyKind("http://host/series/user/pass/77.mkv"),
        )
    }

    @Test
    fun `falls back to the file name when the entry has no name`() {
        val entries = parse(
            """
            #EXTM3U
            #EXTINF:-1,
            http://host/live/channel-one.ts
            """.trimIndent(),
        )

        assertEquals("channel-one", entries[0].name)
    }

    @Test
    fun `decodes windows-1252 playlists`() {
        val content = buildString {
            append("#EXTM3U\n")
            append("#EXTINF:-1,Televisión Española\n")
            append("http://host/tdp.ts\n")
        }
        val bytes = content.toByteArray(charset("windows-1252"))

        assertEquals("Televisión Española", parse(bytes)[0].name)
    }

    @Test
    fun `reads catch-up attributes from the extinf`() {
        val entries = parse(
            """
            #EXTM3U
            #EXTINF:-1 catchup-source="http://host/arc/{channel}/{utc}" catchup-days="7",Archived
            http://host/live.ts
            """.trimIndent(),
        )

        assertEquals("http://host/arc/{channel}/{utc}", entries[0].catchupSource)
        assertEquals(7, entries[0].catchupDays)
    }

    @Test
    fun `a bare catchup type is not taken as a template`() {
        val entries = parse(
            """
            #EXTM3U
            #EXTINF:-1 catchup="default",Plain
            http://host/live.ts
            """.trimIndent(),
        )

        assertNull(entries[0].catchupSource)
        assertEquals("default", entries[0].catchupType)
    }

    @Test
    fun `decodes windows-1252 when the first accent is far into the file`() {
        val content = buildString {
            append("#EXTM3U\n")
            // More than the old 64 KiB sampling window of pure ASCII.
            repeat(3_000) { append("#EXTINF:-1,Channel $it\nhttp://host/$it.ts\n") }
            append("#EXTINF:-1,Televisión Española\n")
            append("http://host/tdp.ts\n")
        }
        val bytes = content.toByteArray(charset("windows-1252"))

        assertEquals("Televisión Española", parse(bytes).last().name)
    }

    @Test
    fun `strips the utf-8 bom`() {
        val bytes = ByteArray(3) { byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())[it] } +
            "#EXTM3U\n#EXTINF:-1,Canal\nhttp://host/c.ts\n".toByteArray(Charsets.UTF_8)

        assertEquals("Canal", parse(bytes)[0].name)
    }

    @Test
    fun `ignores directives and blank lines between the entry and its url`() {
        val entries = parse(
            """
            #EXTM3U
            #EXTINF:-1,Broken

            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #EXTVLCOPT:network-caching=1000
            #EXTINF:-1,Real
            http://host/real.ts
            """.trimIndent(),
        )

        assertEquals(1, entries.size)
        assertEquals("Real", entries[0].name)
        assertTrue(entries[0].url.endsWith("/real.ts"))
    }

    @Test
    fun `a broken extinf does not leak its group into the next entry`() {
        val entries = parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Leaked",Broken
            #EXTINF:-1,Real
            http://host/real.ts
            """.trimIndent(),
        )

        assertEquals(1, entries.size)
        assertEquals("Real", entries[0].name)
        assertNull(entries[0].group)
    }

    @Test
    fun `attributes without quotes are parsed`() {
        val entries = parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id=bare.id group-title=News,Bare
            http://host/bare.ts
            """.trimIndent(),
        )

        assertEquals("bare.id", entries[0].tvgId)
        assertEquals("News", entries[0].group)
    }

    @Test
    fun `an entry with an empty url is dropped`() {
        val entries = parse(
            """
            #EXTM3U
            #EXTINF:-1,No url
            """.trimIndent(),
        )

        assertTrue(entries.isEmpty())
    }

    @Test
    fun `splitName keeps attributes when there is no leading duration`() {
        val split = M3uParser().splitName("tvg-id=foo,Name")
        assertEquals("tvg-id=foo", split.attributes)
        assertEquals("Name", split.name)
    }

    @Test
    fun `parseAttributes handles comma separated bare values`() {
        val attrs = M3uParser.parseAttributes("a=1,b=2")
        assertEquals("1", attrs["a"])
        assertEquals("2", attrs["b"])
    }

    @Test
    fun `header without attributes yields no epg url`() {
        val (header, _) = parseWithHeader("#EXTM3U")

        assertTrue(header.epgUrls.isEmpty())
        assertNull(header.userAgent)
    }

    @Test
    fun `keeps the name when an attribute value contains an apostrophe`() {
        val entries = parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Kids' TV" tvg-name="Rock 'n' Roll",Cartoons
            http://host/kids.ts
            """.trimIndent(),
        )

        assertEquals(1, entries.size)
        assertEquals("Cartoons", entries[0].name)
        assertEquals("Kids' TV", entries[0].group)
    }

    @Test
    fun `detects the charset from a stream that returns a few bytes per read`() {
        val content = buildString {
            append("#EXTM3U\n")
            append("#EXTINF:-1,Televisión Española\n")
            append("http://host/tdp.ts\n")
        }
        val bytes = content.toByteArray(charset("windows-1252"))

        assertEquals("Televisión Española", parse(TrickleStream(bytes, cap = 1))[0].name)
    }

    /** A stream that returns at most [cap] bytes per read, like a slow socket. */
    private class TrickleStream(private val data: ByteArray, private val cap: Int) : InputStream() {
        private var position = 0

        override fun read(): Int = if (position < data.size) data[position++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (position >= data.size) return -1
            val count = minOf(len, cap, data.size - position)
            data.copyInto(b, off, position, position + count)
            position += count
            return count
        }
    }
}
