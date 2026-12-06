package org.navgurukul.ragaclock.data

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
) {
    val isClassical: Boolean get() = pools.contains(POOL_CLASSICAL)
    val isFilmy: Boolean get() = pools.contains(POOL_FILMY)
    val isKabir: Boolean get() = pools.contains(POOL_KABIR)

    companion object {
        const val POOL_CLASSICAL = "classical"
        const val POOL_FILMY = "filmy"
        const val POOL_KABIR = "kabir"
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
