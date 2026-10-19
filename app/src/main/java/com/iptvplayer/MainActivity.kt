package com.iptvplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iptvplayer.core.common.DeviceType
import com.iptvplayer.core.ui.navigation.AppShell
import com.iptvplayer.core.ui.theme.IptvTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val isTv = DeviceType.isTv(this)
        setContent {
            val viewModel: MainViewModel = hiltViewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            IptvTheme(themeMode = settings.themeMode, isTv = isTv) {
                // The window background is dark: the theme paints its own, or the
                // light scheme would show a dark window behind the content.
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    AppShell()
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
}
