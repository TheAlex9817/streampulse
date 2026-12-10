package com.iptvplayer.core.data.local

import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.RecordingRecurrence
import com.iptvplayer.core.data.model.RecordingStatus
import com.iptvplayer.core.data.model.StreamKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Room only ever stores the enum name, but a database restored from a backup or
 * written by an older build can carry an unknown name. Reading must fall back to
 * a safe default instead of crashing the whole query.
 */
class ConvertersTest {

    private val converters = Converters()

    @Test
    fun `playlist type round-trips`() {
        for (type in PlaylistType.entries) {
            assertEquals(type, converters.stringToPlaylistType(converters.playlistTypeToString(type)))
        }
    }

    @Test
    fun `stream kind round-trips`() {
        for (kind in StreamKind.entries) {
            assertEquals(kind, converters.stringToStreamKind(converters.streamKindToString(kind)))
        }
    }

    @Test
    fun `recording enums round-trip`() {
        for (value in RecordingRecurrence.entries) {
            assertEquals(value, converters.stringToRecurrence(converters.recurrenceToString(value)))
        }
        for (value in RecordingStatus.entries) {
            assertEquals(value, converters.stringToRecordingStatus(converters.recordingStatusToString(value)))
        }
    }

    @Test
    fun `an unknown stored name falls back to a default`() {
        assertEquals(PlaylistType.M3U, converters.stringToPlaylistType("RSS"))
        assertEquals(StreamKind.LIVE, converters.stringToStreamKind("PODCAST"))
        assertEquals(RecordingRecurrence.ONCE, converters.stringToRecurrence("YEARLY"))
        assertEquals(RecordingStatus.PENDING, converters.stringToRecordingStatus("BROKEN"))
    }
}
