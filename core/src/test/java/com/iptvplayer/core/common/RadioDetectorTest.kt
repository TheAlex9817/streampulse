package com.iptvplayer.core.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioDetectorTest {

    @Test
    fun `a radio label on the name or the group is radio`() {
        assertTrue(RadioDetector.isRadio("Radio Nacional", null, "http://host/live"))
        assertTrue(RadioDetector.isRadio("Cadena Dial", "Radio", "http://host/live"))
    }

    @Test
    fun `an audio extension is radio`() {
        assertTrue(RadioDetector.isRadio("Music One", null, "http://host/music.mp3?token=1"))
        assertTrue(RadioDetector.isRadio("Jazz", null, "http://host/jazz.ogg"))
    }

    @Test
    fun `a video stream is not radio`() {
        assertFalse(RadioDetector.isRadio("News", "News", "http://host/news.m3u8"))
        assertFalse(RadioDetector.isRadio("Movie", "Films", "http://host/movie.mp4"))
    }

    @Test
    fun `a word containing radio is not the radio label`() {
        assertFalse(RadioDetector.isRadio("Radioland TV", null, "http://host/tv.ts"))
    }
}
