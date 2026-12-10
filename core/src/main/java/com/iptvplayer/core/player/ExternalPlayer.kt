package com.iptvplayer.core.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.iptvplayer.core.R

/**
 * Hands a stream to another app (VLC, MX Player, the system player).
 *
 * The player itself stays the default; this is the escape hatch for a codec or
 * a container the built-in player cannot handle.
 */
object ExternalPlayer {

    /**
     * Best MIME guess from the URL, so the chooser offers video players instead
     * of every app that accepts any content type.
     */
    fun mimeTypeFor(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when (path.substringAfterLast('.', "")) {
            "m3u8" -> "application/x-mpegURL"
            "mpd" -> "application/dash+xml"
            "ts" -> "video/mp2t"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "avi" -> "video/x-msvideo"
            "flv" -> "video/x-flv"
            "mov" -> "video/quicktime"
            else -> "video/*"
        }
    }

    fun intentFor(url: String, title: String?): Intent =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(url), mimeTypeFor(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(Intent.EXTRA_TITLE, title.orEmpty())

    /** Opens [url] elsewhere. Returns false when the device has no player. */
    fun open(context: Context, url: String, title: String? = null): Boolean {
        val chooser = Intent.createChooser(
            intentFor(url, title),
            context.getString(R.string.external_player_choose),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            Toast.makeText(context, R.string.external_player_missing, Toast.LENGTH_SHORT).show()
            false
        }
    }
}
