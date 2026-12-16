package com.iptvplayer.core.data.parser

import com.iptvplayer.core.data.model.StreamKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class PlaylistFormatTest {

    private fun parse(content: String): List<M3uEntry> {
        val entries = ArrayList<M3uEntry>()
        PlaylistFormat.parse(ByteArrayInputStream(content.toByteArray(Charsets.UTF_8))) { entries += it }
        return entries
    }

    private fun header(content: String): M3uHeader =
        PlaylistFormat.parse(ByteArrayInputStream(content.toByteArray(Charsets.UTF_8))) { }

    @Test
    fun `reads an xspf playlist`() {
        val entries = parse(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <playlist version="1" xmlns="http://xspf.org/ns/0/">
              <trackList>
                <track>
                  <location>http://host/one.ts</location>
                  <title>One</title>
                  <annotation>News</annotation>
                  <image>http://host/one.png</image>
                </track>
                <track><location>http://host/two.m3u8</location></track>
                <track><title>No location</title></track>
              </trackList>
            </playlist>
            """.trimIndent(),
        )

        assertEquals(2, entries.size)
        assertEquals("One", entries[0].name)
        assertEquals("http://host/one.ts", entries[0].url)
        assertEquals("News", entries[0].group)
        assertEquals("http://host/one.png", entries[0].logoUrl)
        assertEquals("two", entries[1].name)
    }

    @Test
    fun `reads an otc json playlist`() {
        val content =
            """
            {
              "provider": { "epg": "http://example.com/epg.xml.gz", "archive_days": 3 },
              "categories": { "news": { "name": "News" } },
              "channels": [
                { "category": "news", "name": "News One", "number": 1, "epg_id": "news1",
                  "icon": "http://x/n.png", "url": "http://x/n.m3u8" },
                { "name": "A Movie", "type": "movie", "url": "http://x/m.mp4" },
                { "name": "No url" }
              ]
            }
            """.trimIndent()

        val entries = parse(content)

        assertEquals(2, entries.size)
        assertEquals("News One", entries[0].name)
        assertEquals("News", entries[0].group)
        assertEquals("news1", entries[0].tvgId)
        assertEquals(1, entries[0].channelNumber)
        assertEquals(3, entries[0].catchupDays)
        assertEquals(StreamKind.MOVIE, entries[1].kind)
        assertEquals(listOf("http://example.com/epg.xml.gz"), header(content).epgUrls)
    }

    @Test
    fun `drops null otc epg entries and keeps delimiters and array order`() {
        assertEquals(
            emptyList<String>(),
            header("""{ "provider": { "epg": null }, "channels": [] }""").epgUrls,
        )
        assertEquals(
            listOf("http://a/epg.xml", "http://b/epg.xml"),
            header("""{ "provider": { "epg": [" http://a/epg.xml ", "null", null, " http://b/epg.xml "] }, "channels": [] }""").epgUrls,
        )
        assertEquals(
            listOf("http://a/epg.xml", "http://b/epg.xml"),
            header("""{ "provider": { "epg": " http://a/epg.xml ; ; null ; http://b/epg.xml " }, "channels": [] }""").epgUrls,
        )
    }

    @Test
    fun `reads an enigma2 bouquet`() {
        val entries = parse(
            """
            #NAME Favourites
            #SERVICE 4097:0:1:0:0:0:0:0:0:0:http%3a//host/one.ts:One
            #SERVICE 1:0:19:0:0:0:0:0:0:0:http://host:8080/two.ts:Two
            #SERVICE 1:0:1:0:0:0:0:0:0:0:1:0:0:0:
            """.trimIndent(),
        )

        assertEquals(2, entries.size)
        assertEquals("One", entries[0].name)
        assertEquals("http://host/one.ts", entries[0].url)
        assertEquals("Favourites", entries[0].group)
        assertEquals("Two", entries[1].name)
        assertEquals("http://host:8080/two.ts", entries[1].url)
    }

    @Test
    fun `detects the format from a stream that returns one byte per read`() {
        val content =
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <playlist version="1"><trackList><track>
              <location>http://host/one.ts</location><title>One</title>
            </track></trackList></playlist>
            """.trimIndent()
        val entries = ArrayList<M3uEntry>()
        PlaylistFormat.parse(TrickleStream(content.toByteArray(), cap = 1)) { entries += it }

        assertEquals(1, entries.size)
        assertEquals("One", entries[0].name)
    }

    @Test
    fun `anything else is read as m3u`() {
        val entries = parse("#EXTM3U\n#EXTINF:-1 group-title=\"G\",Channel\nhttp://host/c.ts\n")

        assertEquals(1, entries.size)
        assertEquals("Channel", entries[0].name)
        assertEquals("G", entries[0].group)
        assertTrue(entries[0].url.endsWith("/c.ts"))
    }

    /** A stream that returns at most [cap] bytes per read, like a slow socket. */
    private class TrickleStream(private val data: ByteArray, private val cap: Int) : java.io.InputStream() {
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
