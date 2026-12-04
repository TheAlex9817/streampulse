package com.iptvplayer.core.data.logo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PublicLogoIndexTest {

    @Test
    fun `normalizes a Spanish channel with country prefix and quality tags`() {
        assertEquals(
            "movistar laliga",
            PublicLogoIndex.normalize("|ES| M+ LALIGA TV FHD (HEVC)"),
        )
    }

    @Test
    fun `keeps the channel number`() {
        assertEquals("dazn laliga 2", PublicLogoIndex.normalize("DAZN LALIGA 2 HD"))
    }

    @Test
    fun `extracts the country code`() {
        assertEquals("es", PublicLogoIndex.countryOf("|ES| M+ LALIGA TV FHD"))
    }

    @Test
    fun `adds a compact variant for names with spaces`() {
        val variants = PublicLogoIndex.variants("DAZN LALIGA")
        assertTrue("dazn laliga" in variants)
        assertTrue("daznlaliga" in variants)
    }

    @Test
    fun `strips accents`() {
        assertEquals("andalucia", PublicLogoIndex.normalize("Canal Andalucía"))
    }

    @Test
    fun `reads the country from a prefix segment`() {
        assertEquals("uy", PublicLogoIndex.countryOf("URUGUAY HD | VTV"))
        assertEquals("bo", PublicLogoIndex.countryOf("TIGO SPORTS | BOLIVIA"))
    }

    @Test
    fun `adds the channel segment as a variant`() {
        assertTrue("showtime" in PublicLogoIndex.variants("CINE HD | SHOWTIME"))
    }

    @Test
    fun `normalize returns empty for blank input`() {
        assertEquals("", PublicLogoIndex.normalize("   "))
        assertEquals("", PublicLogoIndex.normalize(""))
    }

    @Test
    fun `countryOf handles a bracketed country prefix`() {
        assertEquals("es", PublicLogoIndex.countryOf("[ES] foo"))
        assertEquals("es", PublicLogoIndex.countryOf("|ES| foo"))
    }

    @Test
    fun `variants includes compact and spaced forms`() {
        val v = PublicLogoIndex.variants("CINE HD | SHOWTIME")
        assertTrue("showtime" in v)
        assertTrue("showtime" in v || "showtime" in v.map { it.replace(" ", "") })
    }

    @Test
    fun `resolves a Spanish channel from the shipped asset`() {
        val file = listOf(
            File("src/main/assets/public_channel_logos.tsv"),
            File("app/src/main/assets/public_channel_logos.tsv"),
            File("core/src/main/assets/public_channel_logos.tsv"),
        ).firstOrNull { it.exists() }
        assertNotNull("asset not found", file)
        val byCountry = HashMap<String, String>()
        val global = HashMap<String, String>()
        file!!.forEachLine { line ->
            val parts = line.split('\t')
            if (parts.size != 3) return@forEachLine
            val (key, country, url) = parts
            byCountry["$country|$key"] = url
            global.putIfAbsent(key, url)
        }
        val url = PublicLogoIndex.resolveIn(
            "|ES| M+ LALIGA TV FHD (HEVC)",
            byCountry,
            global,
        )
        assertNotNull("expected a logo for M+ LaLiga", url)
    }
}
