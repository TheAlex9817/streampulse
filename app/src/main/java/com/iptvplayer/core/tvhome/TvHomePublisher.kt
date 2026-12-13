package com.iptvplayer.core.tvhome

import com.iptvplayer.core.common.bestEffort
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import androidx.core.net.toUri
import android.provider.BaseColumns
import androidx.tvprovider.media.tv.ChannelLogoUtils
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import com.iptvplayer.core.data.repo.CatalogRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Publishes the channels the user pinned to the Android TV home screen.
 *
 * The home shows rows ("channels") of cards ("programs"). We own one row,
 * "StreamPulse", and one card per pinned channel, so the user decides exactly
 * which channels appear instead of the app dumping its whole catalogue.
 * Selecting a card deep-links back into the player.
 */
@Singleton
class TvHomePublisher @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val catalog: CatalogRepository,
) {

    private val mutex = Mutex()

    // The tvprovider builder methods that set a preview program's fields are
    // marked @RestrictTo inside the library, but they are the documented way to
    // publish a preview channel: the platform contract, not an internal detail.
    @android.annotation.SuppressLint("RestrictedApi")
    suspend fun publish() = mutex.withLock {
        withContext(Dispatchers.IO) {
        // The TV provider only exists on a television: a phone is a no-op.
        val helper = runCatching { PreviewChannelHelper(context) }.getOrNull() ?: return@withContext
        val selected = runCatching { catalog.channelsForTvHome() }.getOrDefault(emptyList())

        val existing = runCatching {
            helper.allChannels.firstOrNull { it.displayName == CHANNEL_NAME }
        }.getOrNull()

        // Nothing pinned and no row yet: do not create an empty channel.
        if (selected.isEmpty() && existing == null) return@withContext

        val channelId = existing?.id ?: runCatching {
            helper.publishDefaultChannel(
                PreviewChannel.Builder()
                    .setDisplayName(CHANNEL_NAME)
                    .setAppLinkIntentUri(APP_LINK.toUri())
                    .setLogo(channelLogo())
                    .build(),
            )
        }.getOrNull() ?: return@withContext

        bestEffort {
            ChannelLogoUtils.storeChannelLogo(context, channelId, channelLogo())
        }

        // No WHERE clauses are allowed on the TV provider: it already scopes the
        // query to this app, so every program returned is ours. Rebuild the row
        // from the current selection instead of trying to diff it.
        bestEffort {
            context.contentResolver.query(
                TvContractCompat.PreviewPrograms.CONTENT_URI,
                arrayOf(BaseColumns._ID),
                null,
                null,
                null,
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(BaseColumns._ID)
                while (cursor.moveToNext()) {
                    helper.deletePreviewProgram(cursor.getLong(idColumn))
                }
            }
        }

        for (stream in selected) {
            bestEffort {
                helper.publishPreviewProgram(
                    PreviewProgram.Builder()
                        .setChannelId(channelId)
                        .setType(TvContractCompat.PreviewProgramColumns.TYPE_CHANNEL)
                        .setTitle(stream.displayName)
                        .setDescription(stream.tag.orEmpty())
                        .setPosterArtUri(
                            stream.effectiveLogoUrl?.takeIf { it.startsWith("http") }?.let(Uri::parse),
                        )
                        .setIntentUri("$PLAY_LINK${stream.id}".toUri())
                        .setInternalProviderId(stream.id.toString())
                        .setWeight(selected.indexOf(stream))
                        .build(),
                )
            }
        }
        }
    }

    private fun channelLogo(): Bitmap {
        // The launcher icon is an adaptive icon (XML), which BitmapFactory
        // cannot decode: draw the TV row's logo instead.
        val size = 80
        val bitmap = androidx.core.graphics.createBitmap(size, size)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFF0A84FF.toInt())
        val paint = Paint().apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 34f
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("TV", size / 2f, size / 2f + 12f, paint)
        return bitmap
    }

    private companion object {
        const val CHANNEL_NAME = "StreamPulse"
        const val APP_LINK = "iptvplayer://home"
        const val PLAY_LINK = "iptvplayer://play/"
    }
}
