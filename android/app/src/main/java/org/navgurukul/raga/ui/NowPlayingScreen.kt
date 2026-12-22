package org.navgurukul.raga.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.navgurukul.raga.MainViewModel
import org.navgurukul.raga.UiState
import org.navgurukul.raga.data.Track
import org.navgurukul.raga.player.AudioStage
import org.navgurukul.raga.player.AudioState
import org.navgurukul.raga.player.YouTubeStage
import org.navgurukul.raga.ui.theme.BorderColor
import org.navgurukul.raga.ui.theme.Panel
import org.navgurukul.raga.ui.theme.TextMuted

@Composable
fun NowPlayingScreen(state: UiState, vm: MainViewModel) {
    val context = LocalContext.current
    val track = state.track

    if (state.loading || track == null) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { CircularProgressIndicator() }
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        // 16:9 stage at the top, the way every video app on Android does it.
        // Open recordings get the same slot, drawn rather than filmed.
        val stageModifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(Color.Black)
        if (track.isOpenAudio) {
            AudioStage(
                track = track,
                prahar = state.prahar,
                audio = state.audio,
                onToggle = vm::toggleAudio,
                onSeek = vm::seekAudio,
                modifier = stageModifier,
            )
        } else {
            YouTubeStage(
                videoId = track.videoId,
                modifier = stageModifier,
                onEnded = vm::shuffle,
                onUnplayable = vm::shuffle,
                onPlaying = vm::onPlaybackStarted,
                onStuck = vm::onPlaybackStuck,
            )
        }

        // Without this the app sits on a black rectangle looking broken, which
        // is exactly how the skip loop presented before it was capped.
        if (state.playbackStuck) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Panel)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                Text(
                    if (track.isOpenAudio) "Couldn't reach the Internet Archive"
                    else "Playback isn't working on this device",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (track.isOpenAudio) {
                        "This recording wouldn't stream. Check your connection and tap " +
                            "play to try again, or Shuffle for another."
                    } else {
                        "Several recordings in a row failed to play, so Raga Clock stopped " +
                            "skipping. Your connection may be blocking YouTube, or this device " +
                            "may not support the embedded player. Tap Watch on YouTube to play " +
                            "it there instead."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                )
            }
        }

        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            state.selected?.let { collection ->
                Text(
                    collection.title.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    collection.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                )
                Spacer(Modifier.height(12.dp))
            }

            Text(
                track.title,
                style = MaterialTheme.typography.headlineLarge,
                color = Color.White,
            )
            Spacer(Modifier.height(4.dp))
            Text(track.credit, style = MaterialTheme.typography.bodyLarge, color = TextMuted)

            // Open recordings are shared under licences that ask for credit,
            // so the credit sits with the music, not in a settings page.
            track.audio?.let { audio ->
                Spacer(Modifier.height(8.dp))
                Text(
                    "Internet Archive  ·  ${audio.licenceLabel}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { context.openLink(audio.source) }
                        .padding(vertical = 4.dp),
                )
            }

            if (track.mood.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(track.mood, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
            }

            Spacer(Modifier.height(20.dp))

            ScreenOffFilter(state = state, onChange = vm::setScreenOffOnly)

            // Shuffle is the primary action — this is a discovery app.
            Button(
                onClick = vm::shuffle,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(26.dp),
            ) {
                Icon(Icons.Outlined.Shuffle, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Shuffle  ·  ${state.pool.size} in pool")
            }

            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = vm::toggleSaved,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (state.isSaved) MaterialTheme.colorScheme.primary else TextMuted,
                    ),
                ) {
                    Icon(
                        if (state.isSaved) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = null,
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(if (state.isSaved) "Saved" else "Save")
                }
                OutlinedButton(
                    onClick = {
                        context.shareTrack(
                            track.title,
                            track.credit,
                            track.audio?.source ?: youtubeWatchUrl(track.videoId),
                        )
                        vm.onShared(track)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMuted),
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null)
                    Spacer(Modifier.size(6.dp))
                    Text("Share")
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = {
                    context.openLink(track.audio?.source ?: youtubeWatchUrl(track.videoId))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMuted),
            ) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(if (track.isOpenAudio) "View on Internet Archive" else "Watch on YouTube")
            }

            if (state.askForRating) {
                Spacer(Modifier.height(16.dp))
                RateCard(
                    onRate = { vm.rateTapped(); context.rateOnPlay() },
                    onLater = vm::rateLater,
                )
            }

            Spacer(Modifier.height(22.dp))
            PoolList(state = state, onPlay = vm::play)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * The rest of the pool, so a deep collection can be browsed rather than only
 * shuffled through.
 */
@Composable
private fun PoolList(state: UiState, onPlay: (Track) -> Unit) {
    val pool = state.pool
    if (pool.size <= 1) return
    var expanded by remember { mutableStateOf(false) }

    Text(
        text = if (expanded) "Hide the rest of this pool"
        else "All ${pool.size} recordings in this pool",
        style = MaterialTheme.typography.labelLarge,
        color = TextMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { expanded = !expanded }
            .padding(vertical = 12.dp),
    )

    if (!expanded) return

    Card(
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        LazyColumn(Modifier.heightIn(max = 320.dp)) {
            items(pool, key = { it.videoId }) { item ->
                val playing = item.videoId == state.track?.videoId
                // Inside a raga every title is that raga, so lead with the
                // performer; elsewhere the piece is what distinguishes rows.
                val leadsWithArtist = state.dimension == org.navgurukul.raga.BrowseDimension.RAGA
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPlay(item) }
                        .background(
                            if (playing) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else Color.Transparent
                        )
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (leadsWithArtist) item.credit else item.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (playing) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                        )
                        // An archive tape's title says more than its credit does.
                        val sub = when {
                            !leadsWithArtist -> item.credit
                            item.isOpenAudio -> item.title
                            else -> ""
                        }
                        if (sub.isNotBlank()) {
                            Text(sub, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
                        }
                    }
                    if (item.isOpenAudio) ScreenOffMark()
                }
            }
        }
    }
}

/** Docked above the bottom bar on every screen except Now Playing. */
@Composable
fun MiniPlayer(
    track: Track?,
    audio: AudioState,
    onOpen: () -> Unit,
    onShuffle: () -> Unit,
    onToggle: () -> Unit,
) {
    if (track == null) return
    Row(
        Modifier
            .fillMaxWidth()
            .background(Panel)
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
            )
            Text(
                track.credit,
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
                maxLines = 1,
            )
        }
        // Open recordings play on while you browse, so they get a pause button
        // here; YouTube's own controls live on its player.
        if (track.isOpenAudio) {
            val playing = audio.currentId == track.videoId && audio.isPlaying
            Icon(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "Pause" else "Play",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onToggle)
                    .padding(10.dp),
            )
        }
        Icon(
            Icons.Outlined.Shuffle,
            contentDescription = "Shuffle",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onShuffle)
                .padding(10.dp),
        )
    }
}

/**
 * "Screen-off only": narrow Shuffle to recordings that keep playing when the
 * phone is locked. Shown only where a pool has some, and phrased as a filter on
 * the same pool rather than a separate mode, so the app still feels like one
 * catalogue.
 */
@Composable
private fun ScreenOffFilter(state: UiState, onChange: (Boolean) -> Unit) {
    val count = state.screenOffCount
    if (count == 0) {
        if (state.screenOffOnly) {
            Text(
                "Nothing here plays with the screen off yet, so Shuffle uses the whole pool.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        return
    }
    FilterChip(
        selected = state.screenOffOnly,
        onClick = { onChange(!state.screenOffOnly) },
        label = {
            Text(if (count == 1) "Screen-off only  ·  1 recording" else "Screen-off only  ·  $count recordings")
        },
        leadingIcon = {
            Icon(Icons.Outlined.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
        },
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

/** The small headphones mark on a recording that plays with the screen off. */
@Composable
fun ScreenOffMark() {
    Icon(
        Icons.Outlined.Headphones,
        contentDescription = "Plays with the screen off",
        tint = TextMuted,
        modifier = Modifier.padding(start = 10.dp).size(18.dp),
    )
}

/** A quiet, dismissible nudge: one line, two buttons, no pop-up. */
@Composable
private fun RateCard(onRate: () -> Unit, onLater: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "Enjoying Raga Clock? A rating on Play helps others find it.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onRate, shape = RoundedCornerShape(24.dp)) { Text("Rate on Play") }
                OutlinedButton(
                    onClick = onLater,
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMuted),
                ) { Text("Not now") }
            }
        }
    }
}
