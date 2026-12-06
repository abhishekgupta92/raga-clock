package org.navgurukul.ragaclock.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.graphics.toColorInt

/** Opens a link in a Custom Tab, falling back to whatever can handle it. */
fun Context.openLink(url: String) {
    val intent = CustomTabsIntent.Builder()
        .setShowTitle(true)
        .setUrlBarHidingEnabled(true)
        .build()
    try {
        intent.launchUrl(this, Uri.parse(url))
    } catch (_: ActivityNotFoundException) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }
}

/** Hands the pick to the system share sheet. */
fun Context.shareTrack(title: String, credit: String, videoId: String) {
    val text = buildString {
        append("Right now on Raga Clock: ")
        append(title)
        if (credit.isNotBlank()) append(" — ").append(credit)
        append("\nhttps://www.youtube.com/watch?v=").append(videoId)
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    startActivity(Intent.createChooser(send, null))
}

const val URL_DONATE = "https://www.navgurukul.org/donate"
const val URL_NAVGURUKUL = "https://www.navgurukul.org/"
const val URL_YT_TERMS = "https://www.youtube.com/t/terms"
const val URL_GOOGLE_PRIVACY = "https://policies.google.com/privacy"
const val URL_PRIVACY = "https://abhishekgupta92.github.io/raga-clock/privacy.html"
const val URL_SOURCE = "https://github.com/abhishekgupta92/raga-clock"

fun youtubeWatchUrl(videoId: String) = "https://www.youtube.com/watch?v=$videoId"
