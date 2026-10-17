package com.iptvplayer.core.data.local

import androidx.room.TypeConverter
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.StreamKind

class Converters {

    @TypeConverter
    fun playlistTypeToString(value: PlaylistType): String = value.name

    @TypeConverter
    fun stringToPlaylistType(value: String): PlaylistType =
        runCatching { PlaylistType.valueOf(value) }.getOrDefault(PlaylistType.M3U)

    @TypeConverter
    fun streamKindToString(value: StreamKind): String = value.name

    @TypeConverter
    fun stringToStreamKind(value: String): StreamKind =
        runCatching { StreamKind.valueOf(value) }.getOrDefault(StreamKind.LIVE)
}
