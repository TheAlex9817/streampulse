package com.iptvplayer.core.common

import com.iptvplayer.core.data.model.EpgProgram

/**
 * Applies a channel's guide time offset.
 *
 * Providers sometimes publish the guide in another timezone or an hour late.
 * The offset is stored per channel as minutes to add to every programme time,
 * so the rest of the app always works with corrected times. A non-zero offset
 * returns copies; the stored guide is never rewritten.
 */
object EpgOffset {

    const val MINUTE_MS = 60_000L

    /** The same programme with its times moved by [minutes]. */
    fun shift(program: EpgProgram, minutes: Int): EpgProgram =
        if (minutes == 0) {
            program
        } else {
            program.copy(
                startUtc = program.startUtc + minutes * MINUTE_MS,
                endUtc = program.endUtc + minutes * MINUTE_MS,
            )
        }

    fun shift(programs: List<EpgProgram>, minutes: Int): List<EpgProgram> =
        if (minutes == 0) programs else programs.map { shift(it, minutes) }

    /**
     * The instant to query the provider's guide with: if its times must move by
     * [minutes] to be right, then "now" in that guide is [nowUtcMs] minus them.
     */
    fun providerNow(nowUtcMs: Long, minutes: Int): Long = nowUtcMs - minutes * MINUTE_MS
}
