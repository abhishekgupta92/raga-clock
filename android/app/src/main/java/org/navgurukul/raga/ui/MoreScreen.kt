package org.navgurukul.raga.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.navgurukul.raga.Analytics
import org.navgurukul.raga.ui.theme.Panel
import org.navgurukul.raga.ui.theme.TextMuted

@Composable
fun MoreScreen() {
    val context = LocalContext.current
    var showFeedback by rememberSaveable { mutableStateOf(false) }
    if (showFeedback) FeedbackDialog(onDismiss = { showFeedback = false })

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text("Raga Clock", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Hindustani classical music, played by the clock. Each prahar — one of " +
                "the eight three-hour segments of the day — has its own ragas, and this " +
                "plays one of them for the hour you are actually in.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
        )

        Spacer(Modifier.height(22.dp))

        // Donate is a card rather than a buried link: it is the one thing the
        // app asks of anyone, and it should be easy to find and easy to ignore.
        Card(
            onClick = { context.openLink(URL_DONATE) },
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = Panel),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Favorite,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Support Navgurukul", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "We train young people from underserved backgrounds for careers " +
                            "in tech. This app is free; their education isn't.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted,
                    )
                }
                Icon(
                    Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = TextMuted,
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        Text("Where the music comes from", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "Most recordings are streamed from YouTube in the official YouTube player. " +
                "Raga Clock does not host, download, cache or modify any of them, and they " +
                "stop when you leave the app, as YouTube's rules require.\n\n" +
                "Recordings marked with headphones come from the Internet Archive and are " +
                "in the public domain or under Creative Commons licences, so they keep " +
                "playing with the screen off. Each one shows its performer and licence, " +
                "with a link to where it is archived. Turn on Screen-off only on the " +
                "Playing screen to hear just those.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
        )

        Spacer(Modifier.height(20.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        UsageSwitch()
        LinkRow("Send feedback") { showFeedback = true }
        LinkRow("Share Raga Clock") { context.shareApp() }
        LinkRow("YouTube Terms of Service") { context.openLink(URL_YT_TERMS) }
        LinkRow("Google Privacy Policy") { context.openLink(URL_GOOGLE_PRIVACY) }
        LinkRow("Privacy policy") { context.openLink(URL_PRIVACY) }
        LinkRow("Navgurukul") { context.openLink(URL_NAVGURUKUL) }

        Spacer(Modifier.height(22.dp))
        Text(
            "Concept inspired by Ragya. Pools grow every week; nothing here was ever guessed.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted.copy(alpha = 0.7f),
        )
        Spacer(Modifier.height(28.dp))
    }
}

/** The switch for anonymous usage counts ([Analytics]): on until the listener turns it off. */
@Composable
private fun UsageSwitch() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(Analytics.isOn(context)) }
    fun set(value: Boolean) { on = value; Analytics.setOn(context, value) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { set(!on) }
            .padding(vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("Share anonymous usage", style = MaterialTheme.typography.bodyLarge, color = Color.White)
            Text(
                "Counts recordings played, saved and shared, and whether they failed to play. Never which ones.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
            )
        }
        Switch(on, ::set)
    }
}

@Composable
private fun LinkRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = Color.White)
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = TextMuted)
    }
}
