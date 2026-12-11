package org.navgurukul.raga.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.navgurukul.raga.UiState
import org.navgurukul.raga.data.Keep
import org.navgurukul.raga.ui.theme.TextMuted

/**
 * Saved items and recently played.
 *
 * Without this the app is pure shuffle, and anything you heard is gone the
 * moment you shuffle again.
 */
@Composable
fun LibraryScreen(state: UiState, onOpen: (String) -> Unit) {
    val saved = state.saved
    val recent = state.recent.filterNot { r -> saved.any { it.videoId == r.videoId } }

    if (saved.isEmpty() && recent.isEmpty()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(36.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Filled.Favorite,
                contentDescription = null,
                tint = TextMuted.copy(alpha = 0.4f),
                modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "Nothing saved yet",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Tap Save on something you like and it will appear here, " +
                    "along with the last 30 things you played.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
                textAlign = TextAlign.Center,
            )
        }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp, end = 16.dp, top = 10.dp, bottom = 28.dp,
        ),
    ) {
        if (saved.isNotEmpty()) {
            item { SectionHeading("Saved", Icons.Filled.Favorite) }
            items(saved, key = { "s-${it.videoId}" }) { entry ->
                KeepRow(entry, state.track?.videoId == entry.videoId, onOpen)
            }
        }
        if (recent.isNotEmpty()) {
            item {
                Spacer(Modifier.height(if (saved.isEmpty()) 0.dp else 18.dp))
                SectionHeading("Recently played", Icons.Outlined.History)
            }
            items(recent, key = { "r-${it.videoId}" }) { entry ->
                KeepRow(entry, state.track?.videoId == entry.videoId, onOpen)
            }
        }
    }
}

@Composable
private fun SectionHeading(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 10.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.size(7.dp))
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun KeepRow(entry: Keep, playing: Boolean, onOpen: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onOpen(entry.videoId) }
            .background(
                if (playing) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else Color.Transparent
            )
            .padding(vertical = 11.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                entry.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (playing) MaterialTheme.colorScheme.primary else Color.White,
                maxLines = 2,
            )
            if (entry.credit.isNotBlank()) {
                Text(
                    entry.credit,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                    maxLines = 1,
                )
            }
        }
        // Open recordings are keyed "ia:…" (see Track.audio).
        if (entry.videoId.startsWith("ia:")) ScreenOffMark()
    }
}
