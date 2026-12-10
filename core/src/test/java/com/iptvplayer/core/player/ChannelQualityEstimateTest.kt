package com.iptvplayer.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelQualityEstimateTest {

    @Test
    fun `the usual provider tags name a resolution`() {
        assertEquals("4K", ChannelQuality.estimate("|ES| M+ LALIGA UHD"))
        assertEquals("4K", ChannelQuality.estimate("Sky Sports 4K"))
        assertEquals("1080p", ChannelQuality.estimate("|ES| M+ LALIGA TV FHD (HEVC)"))
        assertEquals("1080p", ChannelQuality.estimate("Canal 1080"))
        assertEquals("720p", ChannelQuality.estimate("ES - DEPORTES HD"))
        assertEquals("480p", ChannelQuality.estimate("Canal SD"))
    }

    @Test
    fun `a full hd tag is not mistaken for plain hd`() {
        assertEquals("1080p", ChannelQuality.estimate("FHD"))
        assertEquals("720p", ChannelQuality.estimate("HD"))
    }

    @Test
    fun `a name without a tag says nothing`() {
        assertNull(ChannelQuality.estimate("|ES| M+ LALIGA TV 2"))
        assertNull(ChannelQuality.estimate("ES - DEPORTES"))
    }
}
