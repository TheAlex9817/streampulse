package com.iptvplayer.core.data.local

import androidx.room.TypeConverter
import com.iptvplayer.core.common.enumOrDefault
import com.iptvplayer.core.data.model.PlaylistType
import com.iptvplayer.core.data.model.StreamKind

class Converters {

    @TypeConverter
    fun playlistTypeToString(value: PlaylistType): String = value.name

    @TypeConverter
    fun stringToPlaylistType(value: String): PlaylistType = enumOrDefault(value, PlaylistType.M3U)

    @TypeConverter
    fun streamKindToString(value: StreamKind): String = value.name

    @TypeConverter
    fun stringToStreamKind(value: String): StreamKind = enumOrDefault(value, StreamKind.LIVE)
}
