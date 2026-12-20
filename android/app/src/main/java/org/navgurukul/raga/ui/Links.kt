package org.navgurukul.raga.ui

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

/**
 * One line of context so a shared recording also explains where it came from.
 * Someone receiving a bare YouTube link has no idea what Raga Clock is, and the
 * recording is the thing most likely to be passed on.
 */
private const val PITCH =
    "Raga Clock plays the Hindustani classical raga that belongs to the hour " +
        "you're in. Free, no ads.\n" +
        "राग क्लॉक: हर पहर का अपना राग, मुफ़्त और बिना विज्ञापन:"

/** Hands the pick to the system share sheet. */
fun Context.shareTrack(title: String, credit: String, url: String) {
    val text = buildString {
        append("Right now on Raga Clock: ")
        append(title)
        if (credit.isNotBlank()) append(" — ").append(credit)
        append('\n').append(url)
        append("\n\n").append(PITCH)
        append('\n').append(URL_PLAY_STORE)
    }
    share(text)
}

/** Shares the app itself. */
fun Context.shareApp() {
    share("$PITCH\n$URL_PLAY_STORE")
}

private fun Context.share(text: String) {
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
const val URL_PLAY_STORE = "https://play.google.com/store/apps/details?id=org.navgurukul.raga"

fun youtubeWatchUrl(videoId: String) = "https://www.youtube.com/watch?v=$videoId"

/** Opens the app's own Play page, where a rating is left. */
fun Context.rateOnPlay() {
    val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=org.navgurukul.raga"))
    try {
        startActivity(market)
    } catch (_: ActivityNotFoundException) {
        openLink(URL_PLAY_STORE)
    }
}
