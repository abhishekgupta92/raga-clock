package org.navgurukul.ragaclock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import org.navgurukul.ragaclock.BrowseDimension
import org.navgurukul.ragaclock.MainViewModel
import org.navgurukul.ragaclock.UiState
import org.navgurukul.ragaclock.data.Collection
import org.navgurukul.ragaclock.ui.theme.BorderColor
import org.navgurukul.ragaclock.ui.theme.Panel
import org.navgurukul.ragaclock.ui.theme.TextMuted
import kotlin.math.abs

@Composable
fun BrowseScreen(state: UiState, vm: MainViewModel, onPlay: () -> Unit) {
    Column(Modifier.fillMaxSize()) {

        // The four catalogue dimensions are tabs within Browse, not app-level
        // destinations — they all answer "what am I browsing by?".
        ScrollableTabRow(
            selectedTabIndex = BrowseDimension.entries.indexOf(state.dimension),
            containerColor = Color.Transparent,
            edgePadding = 12.dp,
        ) {
            BrowseDimension.entries.forEach { dimension ->
                Tab(
                    selected = state.dimension == dimension,
                    onClick = { vm.setDimension(dimension) },
                    text = {
                        Text(
                            when (dimension) {
                                BrowseDimension.PRAHAR -> "Prahar"
                                BrowseDimension.RAGA -> "Raga"
                                BrowseDimension.ARTIST -> "Artists"
                                BrowseDimension.KABIR -> "Kabir"
                            }
                        )
                    },
                )
            }
        }

        // Only the long lists need filtering; 8 praharas and 5 styles do not.
        val searchable = state.dimension == BrowseDimension.RAGA ||
            state.dimension == BrowseDimension.ARTIST
        if (searchable) {
            OutlinedTextField(
                value = state.query,
                onValueChange = vm::setQuery,
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = {
                    Text(
                        if (state.dimension == BrowseDimension.RAGA) "Search ragas"
                        else "Search artists"
                    )
                },
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        val items = state.visibleCollections
        if (items.isEmpty()) {
            Text(
                "No matches.",
                color = TextMuted,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                textAlign = TextAlign.Center,
            )
            return@Column
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 150.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 14.dp, end = 14.dp, top = 6.dp, bottom = 28.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(items, key = { it.key }) { collection ->
                CollectionTile(
                    collection = collection,
                    dimension = state.dimension,
                    selected = collection.key == state.selected?.key,
                    onClick = {
                        vm.select(collection)
                        onPlay()
                    },
                )
            }
        }
    }
}

@Composable
private fun CollectionTile(
    collection: Collection,
    dimension: BrowseDimension,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val border = if (selected) MaterialTheme.colorScheme.primary else BorderColor
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = androidx.compose.foundation.BorderStroke(1.dp, border),
    ) {
        if (dimension == BrowseDimension.ARTIST) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Avatar(collection)
                Spacer(Modifier.height(10.dp))
                Text(
                    collection.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                Text(
                    collection.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Column {
                // Prahar / raga / Kabir tiles lead with generated artwork.
                RagaArt(
                    name = collection.title,
                    prahar = if (collection.prahar >= 0) collection.prahar else 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(15f / 8f),
                )
                Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 9.dp, bottom = 12.dp)) {
                    Text(
                        collection.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                    )
                    Text(
                        collection.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/**
 * A portrait where Wikimedia has a freely-licensed one, and otherwise an
 * initials tile whose colour is derived from the name, so it is stable per
 * artist without storing anything.
 */
@Composable
private fun Avatar(collection: Collection) {
    val hue = (abs(collection.key.hashCode()) % 360).toFloat()
    val base = Color.hsl(hue, 0.45f, 0.32f)
    val second = Color.hsl((hue + 40f) % 360f, 0.40f, 0.22f)

    Box(
        Modifier
            .size(72.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(base, second))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initialsOf(collection.title),
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White.copy(alpha = 0.85f),
            fontWeight = FontWeight.Bold,
        )
        collection.imageUrl?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun initialsOf(name: String): String {
    val words = name.split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> "${words.first().first()}${words.last().first()}".uppercase()
    }
}
