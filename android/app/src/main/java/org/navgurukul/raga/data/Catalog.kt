package org.navgurukul.raga.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The catalogue, as shipped in assets/catalog.json.
 *
 * That file is generated from the web app's data.js / kabir.js / artists.js by
 * tools/export_catalog.py — it is not hand-maintained, so the Android app and
 * the website can never drift apart.
 */
@Serializable
data class Catalog(
    val version: Int = 1,
    val prahars: List<Prahar> = emptyList(),
    val kabirStyles: List<KabirStyle> = emptyList(),
    val artists: List<ArtistInfo> = emptyList(),
    val tracks: List<Track> = emptyList(),
)

@Serializable
data class Prahar(
    val id: Int,
    val start: Int,
    val end: Int,
    val time: String,
    val label: String,
    val familyRaga: String,
    val mood: String = "",
)

@Serializable
data class KabirStyle(
    val id: Int,
    val key: String,
    val label: String,
    val accent: String,
    val blurb: String,
)

@Serializable
data class ArtistInfo(
    val key: String,
    val name: String,
    val img: String? = null,
    val discipline: String? = null,
    val era: String? = null,
)

/**
 * One recording.
 *
 * A recording can belong to more than one collection — Kumar Gandharva's
 * "Nirbhay Nirgun Gun Re" is both a Late Night nirguni bhajan and part of the
 * Kabir Nirgun pool — so membership is a list rather than a single field.
 */
@Serializable
data class Track(
    val videoId: String,
    val title: String,
    val credit: String,
    val mood: String = "",
    val raga: String? = null,
    val artists: List<String> = emptyList(),
    val prahars: List<Int> = emptyList(),
    val pools: List<String> = emptyList(),
    @SerialName("kabirStyles") val kabirStyles: List<String> = emptyList(),
    /**
     * Present only for openly licensed Internet Archive recordings. For those,
     * [videoId] is an "ia:" key rather than a YouTube id, and the app streams
     * the file itself — which is what allows playback with the screen off.
     */
    val audio: OpenAudio? = null,
) {
    /** Can keep playing with the screen off. YouTube recordings never can. */
    val isOpenAudio: Boolean get() = audio != null
    val isClassical: Boolean get() = pools.contains(POOL_CLASSICAL)
    val isFilmy: Boolean get() = pools.contains(POOL_FILMY)
    val isKabir: Boolean get() = pools.contains(POOL_KABIR)

    companion object {
        const val POOL_CLASSICAL = "classical"
        const val POOL_FILMY = "filmy"
        const val POOL_KABIR = "kabir"
    }
}

/** Where an openly licensed recording streams from, and under what terms. */
@Serializable
data class OpenAudio(
    val url: String,
    val seconds: Int = 0,
    /** The Internet Archive item page, which is the attribution link. */
    val source: String,
    val licence: String,
) {
    /** "CC BY-NC 4.0", "Public domain", … for the attribution line. */
    val licenceLabel: String
        get() {
            val path = licence.substringAfter("creativecommons.org/", "").trim('/')
            val parts = path.split('/')
            return when {
                parts.size >= 2 && parts[0] == "licenses" ->
                    "CC " + parts[1].uppercase() + " " + parts.drop(2).joinToString(" ")
                        .replace("de", "DE").trim()
                path.startsWith("publicdomain/zero") -> "CC0"
                path.startsWith("publicdomain") -> "Public domain"
                else -> "Open licence"
            }.trim()
        }
}

/** A browsable group of recordings: one raga, one artist, one prahar, one style. */
data class Collection(
    val key: String,
    val title: String,
    /** Shown under the title in a tile — a count, a gharana, a time range. */
    val subtitle: String,
    val tracks: List<Track>,
    /** Drives the palette. -1 where a group has no time of day (Kabir). */
    val prahar: Int = -1,
    /** Artist portrait, when there is a freely-licensed one. */
    val imageUrl: String? = null,
    val blurb: String? = null,
)
