package com.iptvplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.EpgSearchResult
import kotlinx.coroutines.flow.Flow

@Dao
interface EpgDao {

    /**
     * Every programme that is on air right now. One row per channel at most, so
     * the whole result set comfortably fits in memory and can back the "now
     * playing" label of every row in the channel list.
     */
    @Query(
        """
        SELECT * FROM epg_programs
        WHERE startUtc <= :now AND endUtc > :now
          AND playlistId IN (SELECT id FROM playlists WHERE enabled = 1)
        """,
    )
    fun observeNowPlaying(now: Long): Flow<List<EpgProgram>>

    /** The next instant "now playing" can change: the earliest end still ahead. */
    @Query("SELECT MIN(endUtc) FROM epg_programs WHERE endUtc > :now")
    suspend fun nextBoundary(now: Long): Long?

    @Query(
        """
        SELECT * FROM epg_programs
        WHERE playlistId = :playlistId AND xmltvChannelId = :xmltvChannelId AND endUtc > :now
        ORDER BY startUtc ASC
        LIMIT :limit
        """,
    )
    suspend fun upcoming(
        playlistId: Long,
        xmltvChannelId: String,
        now: Long,
        limit: Int = 3,
    ): List<EpgProgram>

    @Query(
        """
        SELECT * FROM epg_programs
        WHERE playlistId = :playlistId AND xmltvChannelId = :xmltvChannelId
          AND endUtc > :from AND startUtc < :to
        ORDER BY startUtc ASC
        """,
    )
    suspend fun programsInWindow(
        playlistId: Long,
        xmltvChannelId: String,
        from: Long,
        to: Long,
    ): List<EpgProgram>

    @Query(
        """
        SELECT * FROM epg_programs
        WHERE playlistId = :playlistId AND endUtc > :from AND startUtc < :to
        ORDER BY startUtc ASC
        """,
    )
    suspend fun allProgramsInWindow(
        playlistId: Long,
        from: Long,
        to: Long,
    ): List<EpgProgram>

    /**
     * Guide search. Programmes are joined with the channel that carries them so a
     * result can be labelled and opened without a second query. The channel
     * logo needs its own alias: `p.*` already contributes a `logoUrl` column
     * (the programme icon) and the duplicate name was ambiguous.
     */
    @Query(
        """
        SELECT p.*, s.name AS channelName, s.id AS streamId, s.logoUrl AS channelLogoUrl
        FROM epg_programs p
        JOIN streams s ON s.playlistId = p.playlistId
            AND s.epgKey = p.xmltvChannelId
            AND s.kind = 'LIVE'
        WHERE p.title LIKE '%' || :query || '%' AND p.endUtc > :now
        GROUP BY p.id
        ORDER BY p.startUtc ASC
        LIMIT :limit
        """,
    )
    suspend fun searchPrograms(query: String, now: Long, limit: Int = 100): List<EpgSearchResult>

    @Query("SELECT COUNT(DISTINCT xmltvChannelId) FROM epg_programs WHERE playlistId = :playlistId AND endUtc > :now")
    suspend fun epgChannelCount(playlistId: Long, now: Long): Int

    @Query("SELECT COUNT(*) FROM epg_programs WHERE playlistId = :playlistId")
    suspend fun programCount(playlistId: Long): Int

    @Query("SELECT DISTINCT xmltvChannelId FROM epg_programs WHERE playlistId = :playlistId ORDER BY xmltvChannelId ASC")
    suspend fun distinctChannelIds(playlistId: Long): List<String>

    @Query(
        """
        SELECT * FROM epg_programs
        WHERE playlistId = :playlistId AND xmltvChannelId = :xmltvChannelId
          AND startUtc <= :now AND endUtc > :now
        LIMIT 1
        """,
    )
    suspend fun currentProgram(playlistId: Long, xmltvChannelId: String, now: Long): EpgProgram?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrograms(programs: List<EpgProgram>)

    /**
     * Removes every programme of a playlist inside the window. Called just
     * before the new guide batch is written, so a programme whose start time the
     * provider moved replaces its old row instead of coexisting with it.
     */
    @Query(
        """
        DELETE FROM epg_programs
        WHERE playlistId = :playlistId AND endUtc > :windowStart AND startUtc < :windowEnd
        """,
    )
    suspend fun deleteWindowForPlaylist(playlistId: Long, windowStart: Long, windowEnd: Long)

    @Query("DELETE FROM epg_programs WHERE playlistId = :playlistId")
    suspend fun deleteForPlaylist(playlistId: Long)

    @Query("DELETE FROM epg_programs WHERE endUtc < :before")
    suspend fun pruneBefore(before: Long)
}
