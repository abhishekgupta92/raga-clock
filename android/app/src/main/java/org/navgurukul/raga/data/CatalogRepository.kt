package org.navgurukul.raga.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.Calendar

/**
 * Loads the bundled catalogue once and groups it the three ways the UI browses
 * it: by prahar, by raga, by artist (plus the Kabir styles).
 *
 * This mirrors catalog.js on the web so both clients group identically.
 */
class CatalogRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Volatile
    private var cached: Loaded? = null

    data class Loaded(
        val catalog: Catalog,
        val prahars: List<Collection>,
        val ragas: List<Collection>,
        val artists: List<Collection>,
        val kabirStyles: List<Collection>,
    ) {
        val allTracks: List<Track> get() = catalog.tracks
    }

    suspend fun load(): Loaded = cached ?: withContext(Dispatchers.IO) {
        cached ?: build().also { cached = it }
    }

    private fun build(): Loaded {
        val raw = context.assets.open(ASSET).bufferedReader().use { it.readText() }
        val catalog = json.decodeFromString(Catalog.serializer(), raw)

        val byId = catalog.artists.associateBy { it.key }

        // ---- by prahar ------------------------------------------------------
        val prahars = catalog.prahars.map { p ->
            val tracks = catalog.tracks.filter { p.id in it.prahars }
            Collection(
                key = p.id.toString(),
                title = p.familyRaga,
                subtitle = p.time,
                tracks = tracks,
                prahar = p.id,
                blurb = p.mood,
            )
        }

        // ---- by raga --------------------------------------------------------
        val ragas = catalog.tracks
            .filter { it.raga != null }
            .groupBy { it.raga!! }
            .map { (raga, tracks) ->
                Collection(
                    key = raga,
                    title = raga,
                    subtitle = countLabel(tracks.size),
                    tracks = tracks,
                    // Theme a raga by the prahar most of its recordings sit in.
                    prahar = tracks.flatMap { it.prahars }
                        .groupingBy { it }.eachCount()
                        .maxByOrNull { it.value }?.key ?: 5,
                )
            }
            .sortedWith(compareByDescending<Collection> { it.tracks.size }.thenBy { it.title })

        // ---- by artist ------------------------------------------------------
        val artistBuckets = LinkedHashMap<String, MutableList<Track>>()
        // YouTube recordings first: they define which artists get a page. The
        // Archive's credits are uneven ("… and others", tape compilers), so an
        // open recording only joins an artist who already has one, rather than
        // spawning a page for every name on an old tape box.
        val (youtube, open) = catalog.tracks.partition { !it.isOpenAudio }
        (youtube + open).forEach { track ->
            track.artists.forEach { name ->
                val key = artistKey(name)
                if (key.isNotEmpty() && (!track.isOpenAudio || key in artistBuckets)) {
                    val bucket = artistBuckets.getOrPut(key) { mutableListOf() }
                    // The same recording can be credited twice; keep it once.
                    if (bucket.none { it.videoId == track.videoId }) bucket.add(track)
                }
            }
        }
        val artists = artistBuckets.map { (key, tracks) ->
            val info = byId[key]
            Collection(
                key = key,
                title = info?.name ?: key.replaceFirstChar { it.uppercase() },
                subtitle = listOfNotNull(info?.discipline, countLabel(tracks.size))
                    .joinToString(" · "),
                tracks = tracks,
                prahar = tracks.firstOrNull()?.prahars?.firstOrNull() ?: 5,
                imageUrl = info?.img,
                blurb = info?.era,
            )
        }.sortedWith(compareByDescending<Collection> { it.tracks.size }.thenBy { it.title })

        // ---- Kabir ----------------------------------------------------------
        val kabirStyles = catalog.kabirStyles.map { style ->
            val tracks = catalog.tracks.filter { style.key in it.kabirStyles }
            Collection(
                key = style.key,
                title = style.label,
                subtitle = countLabel(tracks.size),
                tracks = tracks,
                prahar = -1,
                blurb = style.blurb,
            )
        }

        return Loaded(catalog, prahars, ragas, artists, kabirStyles)
    }

    companion object {
        private const val ASSET = "catalog.json"

        private val HONORIFIC =
            Regex("^(Pt\\.|Pandit|Ustad|Vidushi|Smt\\.|Dr\\.|Padmashree|Padmshri)\\s+", RegexOption.IGNORE_CASE)
        private val TRAILING_PAREN = Regex("\\s*\\([^)]*\\)\\s*$")

        /** Spelling variants of one person that stripping honorifics can't merge. */
        private val ALIAS = mapOf(
            "ajoy chakrabarty" to "ajoy chakraborty",
            "manjiri asnare kelkar" to "manjiri asanare kelkar",
            "manjiri asanare-kelkar" to "manjiri asanare kelkar",
            "arati ankalikar-tikekar" to "arati ankalikar tikekar",
            "rafi" to "mohammed rafi",
            "shahid parvez" to "shahid parvez khan",
            "m venkatesh kumar" to "venkatesh kumar",
            "ks chitra" to "k s chitra",
            "kj yesudas" to "k j yesudas",
            "kl saigal" to "k l saigal",
            "dv paluskar" to "d v paluskar",
            // Rajan sang as half of the duo; his few solo credits belong there.
            "rajan mishra" to "rajan & sajan mishra",
        )

        fun artistKey(name: String): String {
            var n = TRAILING_PAREN.replace(name.trim(), "").trim()
            var prev: String? = null
            while (prev != n) {
                prev = n
                n = HONORIFIC.replace(n, "").trim()
            }
            val c = n.lowercase().replace(".", "").replace(Regex("\\s+"), " ").trim()
            return ALIAS[c] ?: c
        }

        private fun countLabel(n: Int) = if (n == 1) "1 recording" else "$n recordings"

        /** Which prahar the wall clock is in right now. */
        fun currentPraharId(prahars: List<Prahar>, now: Calendar = Calendar.getInstance()): Int {
            val h = now.get(Calendar.HOUR_OF_DAY) + now.get(Calendar.MINUTE) / 60.0
            return prahars.firstOrNull { p ->
                if (p.end <= 24) h >= p.start && h < p.end else h >= p.start || h < p.end - 24
            }?.id ?: 0
        }
    }
}
