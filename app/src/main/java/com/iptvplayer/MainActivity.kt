package com.iptvplayer

import com.iptvplayer.core.common.bestEffort
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.iptvplayer.core.common.DeviceType
import com.iptvplayer.core.pip.LocalIsInPip
import com.iptvplayer.core.pip.PipController
import com.iptvplayer.core.pip.PipState
import com.iptvplayer.core.ui.navigation.AppShell
import com.iptvplayer.core.ui.theme.IptvTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var pipController: PipController

    private var pipParams: PictureInPictureParams? = null

    /** Channel requested by a TV home card, consumed by the nav host. */
    private var pendingStreamId by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingStreamId = if (savedInstanceState == null) {
            streamIdFrom(intent)
        } else if (savedInstanceState.containsKey(PENDING_STREAM_ID)) {
            savedInstanceState.getLong(PENDING_STREAM_ID)
        } else {
            null
        }
        val isTv = DeviceType.isTv(this)

        // The params are kept fresh while the player reports what it is doing:
        // aspect ratio changes with the stream, and auto-enter must be on only
        // while something is actually playing.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                pipController.state.collect { state -> updatePipParams(state) }
            }
        }

        setContent {
            val viewModel: MainViewModel = hiltViewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val pipState by pipController.state.collectAsStateWithLifecycle()
            IptvTheme(
                themeMode = settings.themeMode,
                primaryAccent = settings.primaryAccent,
                secondaryAccent = settings.secondaryAccent,
                isTv = isTv,
            ) {
                LaunchedEffect(settings.screenBrightness) {
                    window.attributes = window.attributes.apply {
                        screenBrightness = com.iptvplayer.core.common.DisplayPreferences
                            .windowBrightness(settings.screenBrightness)
                    }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        CompositionLocalProvider(LocalIsInPip provides pipState.inPip) {
                            AppShell(
                                startStreamId = pendingStreamId,
                                onStartConsumed = { pendingStreamId = null },
                            )
                        }
                    }
                    // Warm, translucent and non-interactive: it tints without
                    // stealing touches from the UI below.
                    if (settings.nightMode && !pipState.inPip) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Color(
                                        com.iptvplayer.core.common.DisplayPreferences
                                            .nightOverlayArgb().toInt(),
                                    ),
                                ),
                        )
                    }
                }
                // The background work starts once the first frame is on screen:
                // WorkManager is slow to wake up and the viewer does not need
                // it before the app appears.
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    (application as? IptvApplication)?.startBackgroundWork()
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingStreamId?.let { outState.putLong(PENDING_STREAM_ID, it) }
    }

    /** A card on the TV home row asks for one channel. */
    private fun streamIdFrom(intent: Intent?): Long? {
        val uri = intent?.data ?: return null
        if (uri.scheme != "iptvplayer" || uri.host != "play") return null
        return uri.lastPathSegment?.toLongOrNull()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingStreamId = streamIdFrom(intent)
    }

    /** Android 11 and below need the explicit call; 12+ uses auto-enter. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            pipController.state.value.isPlaying
        ) {
            enterPip()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipController.setInPip(isInPictureInPictureMode)
    }

    /** Called by the player overlay's PiP button. */
    fun enterPip() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val params = pipParams ?: return
        bestEffort { enterPictureInPictureMode(params) }
    }

    private fun updatePipParams(state: PipState) {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(state.aspectRatio)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Video is not text: the cross-fade of seamless resizing would smear
            // the picture while the user pinches the window.
            builder.setSeamlessResizeEnabled(false)
            builder.setAutoEnterEnabled(state.isPlaying)
        }
        // The source rect drives the enter/exit animation. The player is
        // full-screen, so the window bounds are the video bounds.
        val rect = Rect()
        if (window?.decorView?.getGlobalVisibleRect(rect) == true && !rect.isEmpty) {
            builder.setSourceRectHint(rect)
        }
        val params = builder.build()
        pipParams = params
        bestEffort { setPictureInPictureParams(params) }
    }

    private companion object {
        const val PENDING_STREAM_ID = "pendingStreamId"
    }
}
