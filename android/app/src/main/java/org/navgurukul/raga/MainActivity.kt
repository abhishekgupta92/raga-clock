package org.navgurukul.raga

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import org.navgurukul.raga.ui.BrowseScreen
import org.navgurukul.raga.ui.LibraryScreen
import org.navgurukul.raga.ui.MiniPlayer
import org.navgurukul.raga.ui.MoreScreen
import org.navgurukul.raga.ui.NowPlayingScreen
import org.navgurukul.raga.ui.theme.Bg
import org.navgurukul.raga.ui.theme.RagaClockTheme
import org.navgurukul.raga.ui.theme.glowFor

private enum class Destination(val labelRes: Int) {
    PLAYING(R.string.nav_playing),
    BROWSE(R.string.nav_browse),
    LIBRARY(R.string.nav_library),
    MORE(R.string.nav_more),
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // Draw behind the status and gesture bars; Scaffold hands the insets
        // back so nothing ends up underneath them.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Analytics.applyChoice(this)
        setContent { RagaClockRoot() }
    }
}

@Composable
private fun RagaClockRoot(vm: MainViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    var destination by rememberSaveable { mutableStateOf(Destination.PLAYING) }

    RagaClockTheme(prahar = state.prahar) {
        // The ambient glow follows the hour, so the app looks like the time of
        // day it is playing for.
        val glow by animateColorAsState(
            targetValue = glowFor(state.prahar),
            animationSpec = tween(900),
            label = "glow",
        )

        // Back from anywhere returns to what's playing before leaving the app.
        BackHandler(enabled = destination != Destination.PLAYING) {
            destination = Destination.PLAYING
        }

        Scaffold(
            // The background is painted by the gradient below, so the Scaffold
            // itself is transparent — but contentColorFor(Transparent) resolves
            // to Unspecified, which left every unstyled Text black on black.
            // The content colour has to be set explicitly.
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            bottomBar = {
                Column {
                    // The docked mini player keeps the current recording one tap
                    // away from every other screen.
                    if (destination != Destination.PLAYING) {
                        MiniPlayer(
                            track = state.track,
                            audio = state.audio,
                            onOpen = { destination = Destination.PLAYING },
                            onShuffle = vm::shuffle,
                            onToggle = vm::toggleAudio,
                        )
                    }
                    BottomBar(
                        current = destination,
                        onSelect = { destination = it },
                    )
                }
            },
        ) { inner ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(glow, Bg), endY = 900f))
                    .padding(inner),
            ) {
                when (destination) {
                    Destination.PLAYING -> NowPlayingScreen(state, vm)
                    Destination.BROWSE -> BrowseScreen(
                        state = state,
                        vm = vm,
                        onPlay = { destination = Destination.PLAYING },
                    )
                    Destination.LIBRARY -> LibraryScreen(
                        state = state,
                        onOpen = { videoId ->
                            vm.playById(videoId)
                            destination = Destination.PLAYING
                        },
                    )
                    Destination.MORE -> MoreScreen()
                }
            }
        }
    }
}

@Composable
private fun BottomBar(current: Destination, onSelect: (Destination) -> Unit) {
    NavigationBar(containerColor = Color(0xF21A1A20)) {
        Destination.entries.forEach { destination ->
            val icon = when (destination) {
                Destination.PLAYING -> Icons.Outlined.PlayCircleOutline
                Destination.BROWSE -> Icons.Outlined.GridView
                Destination.LIBRARY -> Icons.Outlined.FavoriteBorder
                Destination.MORE -> Icons.Outlined.Info
            }
            NavigationBarItem(
                selected = current == destination,
                onClick = { onSelect(destination) },
                icon = { Icon(icon, contentDescription = null) },
                label = { Text(stringResource(destination.labelRes)) },
                alwaysShowLabel = true,
                colors = NavigationBarItemDefaults.colors(),
            )
        }
    }
}
