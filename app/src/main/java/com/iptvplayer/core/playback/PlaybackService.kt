package com.iptvplayer.core.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.iptvplayer.IptvApplication
import com.iptvplayer.MainActivity
import com.iptvplayer.core.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the process alive while audio plays with the screen off and exposes it
 * to the system media controls.
 *
 * It does not own the player or its state: it is an OS adapter for the
 * app-scoped [PlaybackSessionController]. Every transport button and media
 * session callback goes through that single session, so the notification, the
 * headset and the remote all drive the same player.
 */
class PlaybackService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var session: MediaSession
    private var title: String = ""
    private var foregroundStarted = false
    private var observing = false

    /** Test seam; production resolves the app-scoped session from the application. */
    internal var sessionOverride: PlaybackSessionController? = null

    private val playbackSession: PlaybackSessionController?
        get() = sessionOverride ?: (application as? IptvApplication)?.playbackSession

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "StreamPulse").apply {
            setCallback(
                object : MediaSession.Callback() {
                    override fun onPlay() {
                        playbackSession?.play()
                    }

                    override fun onPause() {
                        playbackSession?.pause()
                    }

                    override fun onSkipToNext() {
                        playbackSession?.next()
                    }

                    override fun onSkipToPrevious() {
                        playbackSession?.previous()
                    }

                    override fun onStop() {
                        playbackSession?.pause()
                    }
                },
            )
            isActive = true
        }
        observeSession()
    }

    private fun observeSession() {
        if (observing) return
        val active = playbackSession ?: return
        observing = true
        scope.launch {
            active.playing.collect { playing ->
                if (foregroundStarted) publish(playing)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        observeSession()
        when (intent?.action) {
            ACTION_PREVIOUS -> {
                playbackSession?.previous()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE -> {
                val active = playbackSession ?: return START_NOT_STICKY
                active.togglePlayPause()
                return START_NOT_STICKY
            }
            ACTION_NEXT -> {
                playbackSession?.next()
                return START_NOT_STICKY
            }
        }
        title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, getString(R.string.playback_background_title))
                .build(),
        )
        val playing = playbackSession?.playing?.value == true
        val notification = notification(playing)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foregroundStarted = true
        publish(playing)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        session.isActive = false
        session.release()
        scope.cancel()
        super.onDestroy()
    }

    /** Pushes the state to the session and redraws the notification. */
    private fun publish(playing: Boolean) {
        val state = if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_STOP,
                )
                .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build(),
        )
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, notification(playing))
    }

    private fun notification(playing: Boolean): Notification {
        createChannel()
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(this, CHANNEL_ID)
        return builder
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.playback_background_title))
            .setContentText(title)
            .setContentIntent(open)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_previous),
                    getString(R.string.playback_previous),
                    action(ACTION_PREVIOUS, 1),
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(
                        this,
                        if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    ),
                    getString(if (playing) R.string.playback_pause else R.string.playback_play),
                    action(ACTION_TOGGLE, 2),
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_next),
                    getString(R.string.playback_next),
                    action(ACTION_NEXT, 3),
                ).build(),
            )
            .build()
    }

    private fun action(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.playback_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    companion object {
        internal const val CHANNEL_ID = "background-playback"
        private const val NOTIFICATION_ID = 42
        internal const val ACTION_PREVIOUS = "com.iptvplayer.playback.PREVIOUS"
        internal const val ACTION_TOGGLE = "com.iptvplayer.playback.TOGGLE"
        internal const val ACTION_NEXT = "com.iptvplayer.playback.NEXT"
        internal const val EXTRA_TITLE = "title"

        fun start(context: Context, title: String) {
            val intent = Intent(context, PlaybackService::class.java).putExtra(EXTRA_TITLE, title)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PlaybackService::class.java))
        }
    }
}
