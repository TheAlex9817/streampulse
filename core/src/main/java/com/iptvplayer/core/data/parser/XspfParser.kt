package com.iptvplayer.core.data.parser

import com.iptvplayer.core.common.bestEffort
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import javax.xml.parsers.SAXParserFactory

/**
 * Reads an XSPF playlist (`<playlist version="1"><trackList><track>...`).
 *
 * Each track carries a `<location>` (the stream) and optionally a `<title>`,
 * an `<annotation>` (used as the group) and an `<image>` (the logo). Tracks
 * without a location are dropped.
 */
object XspfParser {

    fun parse(input: InputStream, onEntry: (M3uEntry) -> Unit): M3uHeader {
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
        }
        val parser = factory.newSAXParser()
        val reader = parser.xmlReader
        bestEffort { reader.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        bestEffort { reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        bestEffort { reader.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        parser.parse(InputSource(input), Handler(onEntry))
        return M3uHeader()
    }

    private class Handler(private val onEntry: (M3uEntry) -> Unit) : DefaultHandler() {

        private var inTrack = false
        private var field: String? = null
        private val text = StringBuilder()
        private var location: String? = null
        private var title: String? = null
        private var annotation: String? = null
        private var image: String? = null

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
            when (qName) {
                "track" -> {
                    inTrack = true
                    location = null
                    title = null
                    annotation = null
                    image = null
                }

                "location", "title", "annotation", "image" -> if (inTrack) {
                    field = qName
                    text.setLength(0)
                }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (field != null && length > 0) text.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (qName) {
                "location" -> if (field == "location") location = text.toString().trim()
                "title" -> if (field == "title") title = text.toString().trim()
                "annotation" -> if (field == "annotation") annotation = text.toString().trim()
                "image" -> if (field == "image") image = text.toString().trim()
                "track" -> if (inTrack) {
                    inTrack = false
                    val url = location?.takeIf { it.isNotEmpty() }
                    if (url != null) {
                        onEntry(
                            M3uEntry(
                                name = title?.takeIf { it.isNotEmpty() } ?: nameFromStreamUrl(url),
                                url = url,
                                group = annotation?.takeIf { it.isNotEmpty() },
                                logoUrl = image?.takeIf { it.isNotEmpty() },
                            ),
                        )
                    }
                }
            }
            if (qName == field) {
                field = null
                text.setLength(0)
            }
        }
    }
}
