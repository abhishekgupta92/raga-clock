package org.navgurukul.raga.player

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView

/**
 * The one place video is played.
 *
 * Everything here is a consequence of YouTube's Developer Policies, so read
 * before changing it:
 *
 *  - Playback stays inside the official IFrame player (this library wraps it).
 *    We never extract a stream, and we never hand the URL to another player.
 *  - There is no background playback. III.I.9 prohibits playing content from a
 *    player that is not on the current screen, so the player is released when
 *    the host lifecycle stops. Leaving the app stops the music; that is
 *    deliberate, not an oversight.
 *  - The player's own UI is left alone: we do not hide, overlay or restyle its
 *    controls, and we do not touch its ads (III.I.5, III.I.6).
 *
 * [onEnded] lets the app advance to the next pick the same way the web app
 * does, which is a navigation decision made outside the player rather than any
 * modification of it.
 */
@Composable
fun YouTubeStage(
    videoId: String,
    modifier: Modifier = Modifier,
    onEnded: () -> Unit = {},
    onUnplayable: () -> Unit = {},
    onPlaying: () -> Unit = {},
    onStuck: () -> Unit = {},
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val holder = remember { PlayerHolder() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                // Pause rather than tear down, so returning to the app resumes
                // the same recording instead of starting a fresh one.
                holder.player?.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            YouTubePlayerView(context).apply {
                // The view ties itself to the lifecycle and releases the
                // WebView with it — this is what keeps playback foreground-only.
                lifecycleOwner.lifecycle.addObserver(this)
                enableAutomaticInitialization = false

                // Do NOT set origin() here. Since 13.0.0 the library sets the
                // origin to the app's package itself, and overriding it with a
                // web origin makes YouTube reject every embed with error 152
                // ("This video is unavailable") — which presents as the whole
                // catalogue being dead. Library 12.x fails the same way
                // regardless; 13.x is the floor for working playback.
                val options = IFramePlayerOptions.Builder(context)
                    .controls(1)
                    .autoplay(1)
                    .rel(0)
                    .build()

                initialize(object : AbstractYouTubePlayerListener() {
                    override fun onReady(youTubePlayer: YouTubePlayer) {
                        holder.player = youTubePlayer
                        holder.pending?.let { pendingId ->
                            holder.pending = null
                            youTubePlayer.loadVideo(pendingId, 0f)
                        } ?: youTubePlayer.loadVideo(videoId, 0f)
                        holder.current = videoId
                    }

                    override fun onStateChange(
                        youTubePlayer: YouTubePlayer,
                        state: com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants.PlayerState,
                    ) {
                        if (state == com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants.PlayerState.PLAYING) {
                            holder.consecutiveErrors = 0
                            onPlaying()
                        }
                        if (state == com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants.PlayerState.ENDED) {
                            onEnded()
                        }
                    }

                    override fun onError(
                        youTubePlayer: YouTubePlayer,
                        error: com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants.PlayerError,
                    ) {
                        Log.w("RagaPlayer", "onError=$error current=${holder.current}")
                        holder.consecutiveErrors++
                        if (holder.consecutiveErrors <= MAX_CONSECUTIVE_ERRORS) {
                            onUnplayable()
                        } else {
                            // Skipping further would just spin through the whole
                            // catalogue. Stop and let the UI say so.
                            onStuck()
                        }
                    }
                }, options)
            }
        },
        update = {
            if (holder.current != videoId) {
                holder.current = videoId
                val player = holder.player
                if (player == null) holder.pending = videoId else player.loadVideo(videoId, 0f)
            }
        },
    )
}

private const val MAX_CONSECUTIVE_ERRORS = 4

private class PlayerHolder {
    var player: YouTubePlayer? = null
    var current: String? = null
    /** A video asked for before onReady fired. */
    var pending: String? = null
    /** Reset as soon as anything actually plays. */
    var consecutiveErrors = 0
}
