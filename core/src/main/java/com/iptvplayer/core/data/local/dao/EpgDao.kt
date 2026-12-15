package com.iptvplayer.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.iptvplayer.core.data.local.EpgActiveGeneration
import com.iptvplayer.core.data.model.EpgProgram
import com.iptvplayer.core.data.model.EpgSearchResult
import kotlinx.coroutines.flow.Flow

/**
 * Every read is scoped to the playlist's active generation pointer. Rows of a
 * generation being built (or of an old one waiting to be cleaned) are invisible
 * until `epg_active_generation` points to them.
 */
@Dao
interface EpgDao {

    /**
     * Every programme that is on air right now. One row per channel at most, so
     * the whole result set comfortably fits in memory and can back the "now
     * playing" label of every row in the channel list.
     */
    @Query(
        """
        SELECT p.* FROM epg_programs p
        JOIN epg_active_generation g
          ON g.playlistId = p.playlistId AND g.generation = p.generation
        WHERE p.startUtc <= :now AND p.endUtc > :now
          AND p.playlistId IN (SELECT id FROM playlists WHERE enabled = 1)
        """,
    )
    fun observeNowPlaying(now: Long): Flow<List<EpgProgram>>

    /** The next instant "now playing" can change: the earliest end still ahead. */
    @Query(
        """
        SELECT MIN(p.endUtc) FROM epg_programs p
        JOIN epg_active_generation g
          ON g.playlistId = p.playlistId AND g.generation = p.generation
        WHERE p.endUtc > :now
        """,
    )
    suspend fun nextBoundary(now: Long): Long?

    @Query(
        """
        SELECT p.* FROM epg_programs p
        JOIN epg_active_generation g
          ON g.playlistId = p.playlistId AND g.generation = p.generation
        WHERE p.playlistId = :playlistId AND p.xmltvChannelId = :xmltvChannelId
          AND p.endUtc > :now
        ORDER BY p.startUtc ASC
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
        SELECT p.* FROM epg_programs p
        JOIN epg_active_generation g
          ON g.playlistId = p.playlistId AND g.generation = p.generation
        WHERE p.playlistId = :playlistId AND p.xmltvChannelId = :xmltvChannelId
          AND p.endUtc > :from AND p.startUtc < :to
        ORDER BY p.startUtc ASC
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
        SELECT p.* FROM epg_programs p
        JOIN epg_active_generation g
          ON g.playlistId = p.playlistId AND g.generation = p.generation
        WHERE p.playlistId = :playlistId AND p.endUtc > :from AND p.startUtc < :to
        ORDER BY p.startUtc ASC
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
        JOIN epg_active_generation g
          ON g.playlistId = p.playlistId AND g.generation = p.generation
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

    @Query(
        """
        SELECT COUNT(DISTINCT p.xmltvChannelId) FROM epg_programs p
        JOIN epg_active_generation g
          ON g.playlistId = p.playlistId AND g.generation = p.generation
        WHERE p.playlistId = :playlistId AND p.endUtc > :now
        """,
    )
    suspend fun epgChannelCount(playlistId: Long, now: Long): Int

    @Query(
        """
        SELECT COUNT(*) FROM epg_programs p
        JOIN epg_active_generation g
          ON g.playlistId = p.playlistId AND g.generation = p.generation
        WHERE p.playlistId = :playlistId
        """,
    )
    suspend fun programCount(playlistId: Long): Int

    @Query(
        """
        SELECT DISTINCT p.xmltvChannelId FROM epg_programs p
        JOIN epg_active_generation g
          ON g.playlistId = p.playlistId AND g.generation = p.generation
        WHERE p.playlistId = :playlistId
        ORDER BY p.xmltvChannelId ASC
        """,
    )
    suspend fun distinctChannelIds(playlistId: Long): List<String>

    @Query(
        """
        SELECT p.* FROM epg_programs p
        JOIN epg_active_generation g
          ON g.playlistId = p.playlistId AND g.generation = p.generation
        WHERE p.playlistId = :playlistId AND p.xmltvChannelId = :xmltvChannelId
          AND p.startUtc <= :now AND p.endUtc > :now
        LIMIT 1
        """,
    )
    suspend fun currentProgram(playlistId: Long, xmltvChannelId: String, now: Long): EpgProgram?

    @Query("SELECT generation FROM epg_active_generation WHERE playlistId = :playlistId")
    suspend fun activeGeneration(playlistId: Long): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProgramsRaw(programs: List<EpgProgram>)

    /**
     * Seeds rows directly (tests and legacy callers). If the playlist has no
     * active pointer yet, the highest generation just inserted becomes active so
     * the seeded guide is readable; an existing pointer is never moved.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertActiveGenerationIfAbsent(pointer: EpgActiveGeneration)

    @Transaction
    suspend fun insertPrograms(programs: List<EpgProgram>) {
        if (programs.isEmpty()) return
        insertProgramsRaw(programs)
        programs.groupBy { it.playlistId }.forEach { (playlistId, rows) ->
            insertActiveGenerationIfAbsent(
                EpgActiveGeneration(
                    playlistId = playlistId,
                    generation = rows.maxOf { it.generation },
                ),
            )
        }
    }

    /**
     * Removes every programme of the active generation of a playlist inside the
     * window. Called just before the new guide batch is written, so a programme
     * whose start time the provider moved replaces its old row instead of
     * coexisting with it.
     */
    @Query(
        """
        DELETE FROM epg_programs
        WHERE playlistId = :playlistId AND endUtc > :windowStart AND startUtc < :windowEnd
          AND generation = (
            SELECT generation FROM epg_active_generation WHERE playlistId = :playlistId
          )
        """,
    )
    suspend fun deleteWindowForPlaylist(playlistId: Long, windowStart: Long, windowEnd: Long)

    /** Removes expired programmes of one active playlist generation only. */
    @Query(
        """
        DELETE FROM epg_programs
        WHERE playlistId = :playlistId AND endUtc < :before
          AND generation = (
            SELECT generation FROM epg_active_generation WHERE playlistId = :playlistId
          )
        """,
    )
    suspend fun pruneBeforeForPlaylist(playlistId: Long, before: Long)
}
