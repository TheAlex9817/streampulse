package com.iptvplayer.core.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure helpers on the Room entities. They are the arithmetic the UI relies on
 * (progress bars, resume points, favourite identity) and need no device.
 */
class ModelHelpersTest {

    // ------------------------------------------------------------------ Stream

    @Test
    fun `displayName prefers the name, then the channel number, then the uid`() {
        assertEquals("BBC One", stream(name = "BBC One", channelNumber = 7, uid = "u").displayName)
        assertEquals("7", stream(name = "  ", channelNumber = 7, uid = "u").displayName)
        assertEquals("u", stream(name = "", channelNumber = null, uid = "u").displayName)
    }

    @Test
    fun `favouriteKey is scoped to the playlist`() {
        assertEquals("3:abc", stream(playlistId = 3, uid = "abc").favouriteKey)
    }

    // ---------------------------------------------------------------- Playlist

    @Test
    fun `hasCredentials needs both a username and a password`() {
        assertTrue(Playlist(name = "p", type = PlaylistType.XTREAM, url = "u", username = "u", password = "p").hasCredentials)
        assertFalse(Playlist(name = "p", type = PlaylistType.XTREAM, url = "u", username = "u", password = "").hasCredentials)
        assertFalse(Playlist(name = "p", type = PlaylistType.XTREAM, url = "u", username = "u", password = null).hasCredentials)
    }

    // --------------------------------------------------------------- EpgProgram

    @Test
    fun `duration is clamped to zero for an inverted programme`() {
        assertEquals(0L, epg(start = 10_000, end = 5_000).durationMs)
        assertEquals(60_000L, epg(start = 0, end = 60_000).durationMs)
    }

    @Test
    fun `progressAt is clamped to the programme`() {
        val p = epg(start = 1_000, end = 3_000)
        assertEquals(0f, p.progressAt(0), 0.0001f)
        assertEquals(0.5f, p.progressAt(2_000), 0.0001f)
        assertEquals(1f, p.progressAt(9_999), 0.0001f)
    }

    @Test
    fun `progressAt of a zero-length programme is zero`() {
        assertEquals(0f, epg(start = 1_000, end = 1_000).progressAt(1_000), 0.0001f)
    }

    @Test
    fun `mapKey scopes the xmltv channel to the playlist`() {
        assertEquals("7:channel.es", EpgProgram.mapKey(7, "channel.es"))
    }

    // -------------------------------------------------------------- WatchHistory

    @Test
    fun `progress is clamped and safe with no duration`() {
        assertEquals(0f, history(position = 10, duration = 0).progress, 0.0001f)
        assertEquals(0.5f, history(position = 500, duration = 1_000).progress, 0.0001f)
        assertEquals(1f, history(position = 2_000, duration = 1_000).progress, 0.0001f)
    }

    @Test
    fun `a long movie near its end is finished`() {
        assertTrue(history(position = 3_595_000, duration = 3_600_000).isFinished)
        assertFalse(history(position = 3_565_000, duration = 3_600_000).isFinished)
    }

    @Test
    fun `an unwatched item is never finished`() {
        assertFalse(history(position = 0, duration = 3_600_000).isFinished)
        // A clip shorter than the finish margin must not count as finished at 0.
        assertFalse(history(position = 0, duration = 20_000).isFinished)
    }

    @Test
    fun `a short clip is only finished past its halfway point`() {
        assertFalse(history(position = 6_000, duration = 20_000).isFinished)
        assertTrue(history(position = 15_000, duration = 20_000).isFinished)
    }

    @Test
    fun `history keys identify the watched row`() {
        assertEquals("stream:9", WatchHistory.streamKey(9))
        assertEquals("episode:4", WatchHistory.episodeKey(4))
    }

    private fun stream(
        playlistId: Long = 1,
        name: String = "n",
        channelNumber: Int? = null,
        uid: String = "u",
    ) = Stream(playlistId = playlistId, name = name, streamUrl = "http://x", channelNumber = channelNumber, uid = uid)

    private fun epg(start: Long, end: Long) = EpgProgram(
        playlistId = 1,
        xmltvChannelId = "c",
        title = "t",
        startUtc = start,
        endUtc = end,
    )

    private fun history(position: Long, duration: Long) = WatchHistory(
        key = "stream:1",
        playlistId = 1,
        kind = StreamKind.MOVIE,
        title = "t",
        positionMs = position,
        durationMs = duration,
    )
}
