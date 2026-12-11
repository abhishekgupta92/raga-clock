package org.navgurukul.raga.player

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.navgurukul.raga.data.Track
import org.navgurukul.raga.ui.ragaArtBitmap
import java.io.File

/** What the screen needs to draw the audio stage and the mini player. */
data class AudioState(
    val connected: Boolean = false,
    /** The "ia:" id of the item the service is on, if any. */
    val currentId: String? = null,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val error: Boolean = false,
)

/**
 * The app's side of [PlaybackService]: a MediaController plus the little state
 * the UI watches. Only [Track]s with [Track.audio] are ever queued here.
 *
 * [onAdvanced] fires when the service moves to another recording by itself —
 * one ended, or the lock-screen Next button — so the app can show it.
 */
class OpenAudioPlayer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onAdvanced: (id: String) -> Unit,
    private val onFailed: () -> Unit,
) {
    private val _state = MutableStateFlow(AudioState())
    val state: StateFlow<AudioState> = _state.asStateFlow()

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()
    private var ticker: Job? = null
    private var queueJob: Job? = null
    /** Set while we are the ones changing the item, so it isn't reported back. */
    private var settingQueue = false

    /** Called once the controller is up: whatever the service was already on. */
    var onConnected: (currentId: String?, playing: Boolean) -> Unit = { _, _ -> }

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val f = MediaController.Builder(context, token).buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(listener)
            publish()
            onConnected(c.currentMediaItem?.mediaId, c.playWhenReady)
            pending.toList().forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(context))
    }

    private fun withController(action: (MediaController) -> Unit) {
        controller?.let(action) ?: pending.add(action)
    }

    /**
     * Plays [track], then carries on through [rest] — the other open
     * recordings in the same pool — so the music keeps going with the screen
     * off. If [track] is already queued, just jumps to it.
     */
    fun play(track: Track, rest: List<Track>) {
        // Show the new recording at once; the queue may take a moment to build.
        _state.value = _state.value.copy(currentId = track.videoId, error = false,
            positionMs = 0L, durationMs = (track.audio?.seconds ?: 0) * 1000L)
        queueJob?.cancel()
        queueJob = scope.launch {
            // Drawing lock-screen art is real work: never on the main thread.
            val queue = listOf(track) + rest.filter { it.videoId != track.videoId }
            val items = withContext(Dispatchers.Default) { queue.mapNotNull { it.toMediaItem() } }
            withController { c ->
                val index = (0 until c.mediaItemCount).firstOrNull {
                    c.getMediaItemAt(it).mediaId == track.videoId
                }
                settingQueue = true
                if (index != null) {
                    if (index != c.currentMediaItemIndex) c.seekTo(index, 0L)
                } else {
                    c.setMediaItems(items, 0, 0L)
                    c.prepare()
                }
                c.play()
                settingQueue = false
                publish()
            }
        }
    }

    fun toggle() = withController { c ->
        if (c.playWhenReady) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(c.currentMediaItemIndex, 0L)
            c.play()
        }
    }

    fun seekTo(ms: Long) = withController { it.seekTo(ms) }

    /** Something from YouTube is playing now; two raagas at once is noise. */
    fun pause() = withController { it.pause() }

    fun release() {
        ticker?.cancel()
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish()

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val id = mediaItem?.mediaId ?: return
            if (!settingQueue && id != _state.value.currentId) {
                _state.value = _state.value.copy(currentId = id)
                onAdvanced(id)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.value = _state.value.copy(error = true)
            // One dead link shouldn't end the listening: move on if we can.
            val c = controller
            if (c != null && c.hasNextMediaItem()) {
                c.seekToNextMediaItem()
                c.prepare()
                c.play()
            } else {
                onFailed()
            }
        }
    }

    private fun publish() {
        val c = controller ?: return
        _state.value = _state.value.copy(
            connected = true,
            currentId = c.currentMediaItem?.mediaId ?: _state.value.currentId,
            isPlaying = c.isPlaying,
            buffering = c.playbackState == Player.STATE_BUFFERING && c.playWhenReady,
            positionMs = c.currentPosition.coerceAtLeast(0L),
            durationMs = c.duration.takeIf { it > 0 } ?: _state.value.durationMs,
        )
        // Only tick the progress bar while something is actually moving.
        if (c.isPlaying && ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive) {
                    delay(500)
                    val cc = controller ?: break
                    _state.value = _state.value.copy(positionMs = cc.currentPosition.coerceAtLeast(0L))
                    if (!cc.isPlaying) break
                }
            }
        }
    }

    /**
     * Lock-screen and notification art: the raga's own picture, drawn once
     * into the app's cache and handed over as a file, so a long queue doesn't
     * push a megabyte of JPEGs through the media session.
     */
    private fun artUri(name: String, prahar: Int): Uri? = runCatching {
        val dir = File(context.cacheDir, "raga-art").apply { mkdirs() }
        val safe = name.lowercase().replace(Regex("[^a-z0-9]+"), "-")
        val file = File(dir, "v1-$safe-$prahar.jpg")
        if (!file.exists()) {
            val bmp = ragaArtBitmap(name, prahar, 384, 384).asAndroidBitmap()
            val tmp = File(dir, file.name + ".tmp")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            tmp.renameTo(file)
        }
        Uri.fromFile(file)
    }.getOrNull()

    private fun Track.toMediaItem(): MediaItem? {
        val audio = audio ?: return null
        val prahar = prahars.firstOrNull() ?: 5
        val art = artUri(raga ?: title, prahar)
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(credit)
            .setAlbumTitle(raga?.let { "Raga $it · Raga Clock" } ?: "Raga Clock")
            .apply { art?.let { setArtworkUri(it) } }
            .build()
        return MediaItem.Builder()
            .setMediaId(videoId)
            .setUri(audio.url)
            .setMediaMetadata(metadata)
            .build()
    }
}
