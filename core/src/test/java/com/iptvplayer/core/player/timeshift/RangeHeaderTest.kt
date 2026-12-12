package com.iptvplayer.core.player.timeshift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The `Range: bytes=N-` shapes a player sends when it resumes a segment. */
class RangeHeaderTest {

    @Test
    fun `a start offset is read`() {
        assertEquals(0L, rangeStart("bytes=0-"))
        assertEquals(1024L, rangeStart("bytes=1024-"))
        assertEquals(1024L, rangeStart("bytes=1024-2048"))
        assertEquals(7L, rangeStart("BYTES=7-"))
    }

    @Test
    fun `a suffix range is not guessed`() {
        // "The last 100 bytes" is not "from 100": answering it with the wrong
        // offset would corrupt the piece the player is resuming.
        assertNull(rangeStart("bytes=-100"))
        assertNull(rangeStart("items=0-10"))
        assertNull(rangeStart("bytes="))
        assertNull(rangeStart(null))
    }
}
