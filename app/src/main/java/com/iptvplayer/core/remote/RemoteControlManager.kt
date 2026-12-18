package com.iptvplayer.core.remote

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.net.toUri
import com.iptvplayer.MainActivity
import com.iptvplayer.R
import com.iptvplayer.core.common.bestEffort
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.di.ApplicationScope
import com.iptvplayer.core.playback.PlaybackSessionController
import com.iptvplayer.core.security.ParentalGate
import com.iptvplayer.core.sync.LanAddress
import com.iptvplayer.feature.guide.SpoilerMode
import com.iptvplayer.feature.guide.spoilerSafeCompanionState
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * The target side of remote control: starts the server and the mDNS record while
 * the feature is on, and answers the commands against the local player.
 *
 * Off by default; the switch lives in Settings and the PIN is generated the first
 * time it is turned on.
 */
@Singleton
class RemoteControlManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val catalog: CatalogRepository,
    private val playbackSession: PlaybackSessionController,
    private val parentalGate: ParentalGate,
    @ApplicationScope private val scope: CoroutineScope,
) {

    data class Status(
        val deviceName: String = "",
        val enabled: Boolean = false,
        val pin: String = "",
        val url: String? = null,
    )

    private val _status = MutableStateFlow(Status(deviceName = deviceName()))
    val status: StateFlow<Status> = _status.asStateFlow()

    private var server: RemoteServer? = null
    private var advertiser: RemoteAdvertiser? = null

    /**
     * The server answers on a network thread and ExoPlayer only accepts calls on
     * the main one: every player command is posted, never called where it lands.
     */
    private val main = Handler(Looper.getMainLooper())

    private val target = object : RemoteTarget {
        override fun state(): RemoteState {
            val now = playbackSession.nowPlaying.value
            val playing = playbackSession.playing.value
            return spoilerSafeCompanionState(
                state = RemoteState(
                    device = _status.value.deviceName,
                    title = now?.title.orEmpty(),
                    playing = playing,
                    positionMs = if (playing) playbackSession.positionMs() else 0L,
                    kind = now?.kind?.name ?: "LIVE",
                    // The player already keeps now/next with the channel's guide
                    // offset applied; the companion only reads it.
                    nowTitle = playbackSession.now.value?.title,
                    nextTitle = playbackSession.next.value?.title,
                ),
                enabled = SpoilerMode.enabled,
                placeholder = context.getString(R.string.spoiler_hidden_programme),
            )
        }

        override fun play(url: String, name: String, kind: String): Boolean {
            // The controller sends a URL; this device needs its own row to open
            // the channel with its guide and zapping. A URL that is not in this
            // catalogue is refused instead of playing something blind.
            val stream = runBlocking { catalog.channelByUrl(url) } ?: return false
            val intent = Intent(
                Intent.ACTION_VIEW,
                "iptvplayer://play/${stream.id}".toUri(),
                context,
                MainActivity::class.java,
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            main.post { bestEffort { context.startActivity(intent) } }
            return true
        }

        override fun control(action: String, positionMs: Long?): Boolean {
            if (!playbackSession.isActive) return false
            if (action == RemoteActions.SEEK && (positionMs == null || positionMs < 0)) return false
            main.post {
                if (!playbackSession.isActive) return@post
                bestEffort {
                    when (action) {
                        RemoteActions.PLAY, RemoteActions.RESUME -> playbackSession.play()
                        RemoteActions.PAUSE, RemoteActions.STOP -> playbackSession.pause()
                        RemoteActions.NEXT -> playbackSession.next()
                        RemoteActions.PREVIOUS -> playbackSession.previous()
                        RemoteActions.SEEK -> playbackSession.seekTo(positionMs ?: 0L)
                    }
                }
            }
            return true
        }

        /**
         * Navigation, ordinary search text and Multiview from the paired
         * phone. Runs on the server's thread, so the catalogue read blocks
         * here (never the UI) exactly like [play] does.
         */
        override fun companion(command: RemoteCommand): Boolean = when (command.action) {
            RemoteActions.NAVIGATE -> openSection(command.target.orEmpty())
            RemoteActions.SEARCH -> command.text?.takeIf { it.isNotBlank() }?.let { text ->
                LiveCompanion.search(text)
                wake()
                true
            } ?: false
            RemoteActions.MULTIVIEW -> openMultiview(command)
            else -> false
        }
    }

    /**
     * Opens a section of this app, from the fixed list the protocol allows.
     * The phone never types into another app and never asks for a URL.
     */
    private fun openSection(target: String): Boolean {
        if (target !in RemoteNavigation.ALL) return false
        LiveCompanion.navigate(target)
        wake()
        return true
    }

    /**
     * Puts one live channel in Multiview. The channel is resolved here, on
     * this device's catalogue, and re-checked against the parental policy:
     * the id or name the phone sent is a hint, this device decides.
     */
    private fun openMultiview(command: RemoteCommand): Boolean {
        val stream = runBlocking { resolveMultiviewChannel(command, catalog, parentalGate) } ?: return false
        LiveCompanion.navigate(RemoteNavigation.MULTIVIEW, listOf(stream.id))
        wake()
        return true
    }

    /** Shows the app so the command the phone sent is actually seen. */
    private fun wake() {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        main.post { bestEffort { context.startActivity(intent) } }
    }

    /** Follows the setting from app start on, so a device restores its server. */
    fun start() {
        scope.launch {
            settings.settings
                .map {
                    Triple(it.remoteControlEnabled, it.remoteControlPin, it.remoteControlDeviceId)
                }
                .distinctUntilChanged()
                .collect { (enabled, pin, installId) ->
                    // An install that predates the stable id gets one now; the
                    // write re-emits and the server starts on the next pass.
                    if (enabled && installId.isBlank()) {
                        settings.setRemoteControlDeviceId(UUID.randomUUID().toString())
                        return@collect
                    }
                    apply(enabled, pin, installId)
                }
        }
    }

    /** Turns the feature on (generating the PIN the first time) or off. */
    suspend fun setEnabled(enabled: Boolean) {
        val current = settings.settings.first()
        val pin = if (enabled && current.remoteControlPin.length != PIN_LENGTH) {
            "%04d".format(Random.nextInt(10_000)).also { settings.setRemoteControlPin(it) }
        } else {
            current.remoteControlPin
        }
        if (enabled && current.remoteControlDeviceId.isBlank()) {
            settings.setRemoteControlDeviceId(UUID.randomUUID().toString())
        }
        settings.setRemoteControl(enabled)
    }

    /**
     * Replaces the PIN. Shown to a guest once, it stops being a secret: this is
     * the only way to revoke it without turning the feature off. The settings
     * collector restarts the server with the new value.
     */
    suspend fun regeneratePin() {
        settings.setRemoteControlPin("%04d".format(Random.nextInt(10_000)))
    }

    private fun apply(enabled: Boolean, pin: String, installId: String) {
        if (!enabled || pin.length != PIN_LENGTH) {
            stopLink()
            _status.value = _status.value.copy(enabled = false, pin = pin, url = null)
            return
        }
        if (server != null && _status.value.pin == pin && _status.value.url != null) {
            _status.value = _status.value.copy(enabled = true)
            return
        }
        stopLink()
        // No LAN (or the port cannot be bound): the choice stays on, and the
        // screen says so instead of silently flipping the switch back.
        val started = LanAddress.localIpv4()?.let { RemoteServer(it, pin, target) }
        val url = started?.start()
        if (started == null || url == null) {
            _status.value = _status.value.copy(enabled = true, pin = pin, url = null)
            return
        }
        server = started
        advertiser = RemoteAdvertiser(context).also {
            it.start(_status.value.deviceName, started.port(), installId)
        }
        _status.value = _status.value.copy(enabled = true, pin = pin, url = url)
    }

    private fun stopLink() {
        advertiser?.stop()
        advertiser = null
        server?.stop()
        server = null
    }

    private fun deviceName(): String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
            ?.takeIf { it.isNotBlank() }
            ?: Build.MODEL?.takeIf { it.isNotBlank() }
            ?: "Android"

    private companion object {
        const val PIN_LENGTH = 4
    }
}
