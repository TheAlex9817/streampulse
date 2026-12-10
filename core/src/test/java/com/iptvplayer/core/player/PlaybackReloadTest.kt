package com.iptvplayer.core.player

import com.iptvplayer.core.data.model.StreamKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackReloadTest {

    @Test
    fun `only the pipeline settings need a reload`() {
        val base = PlaybackTuning(audioDelayMs = 0, hardwareDecoding = true)
        assertFalse(PlaybackReload.needsReload(base, base.copy()))
        assertTrue(PlaybackReload.needsReload(base, base.copy(audioDelayMs = 200)))
        assertTrue(PlaybackReload.needsReload(base, base.copy(hardwareDecoding = false)))
    }

    @Test
    fun `a captured position wins, even zero`() {
        assertEquals(5_000L, PlaybackReload.resumePosition(StreamKind.LIVE, 5_000L, 9_000L))
        assertEquals(0L, PlaybackReload.resumePosition(StreamKind.MOVIE, 0L, 9_000L))
    }

    @Test
    fun `without a capture, live starts at the edge and vod from history`() {
        assertEquals(0L, PlaybackReload.resumePosition(StreamKind.LIVE, null, 9_000L))
        assertEquals(9_000L, PlaybackReload.resumePosition(StreamKind.MOVIE, null, 9_000L))
    }
}
