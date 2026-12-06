package org.navgurukul.raga

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.navgurukul.raga.data.Catalog
import org.navgurukul.raga.data.CatalogRepository
import org.navgurukul.raga.data.Collection
import org.navgurukul.raga.data.Keep
import org.navgurukul.raga.data.Prefs
import org.navgurukul.raga.data.Track

enum class BrowseDimension { PRAHAR, RAGA, ARTIST, KABIR }

data class UiState(
    val loading: Boolean = true,
    val catalog: Catalog? = null,
    val dimension: BrowseDimension = BrowseDimension.PRAHAR,
    val collections: List<Collection> = emptyList(),
    val selected: Collection? = null,
    val track: Track? = null,
    val saved: List<Keep> = emptyList(),
    val recent: List<Keep> = emptyList(),
    val query: String = "",
    /** Set when playback has failed repeatedly, so the UI can say so. */
    val playbackStuck: Boolean = false,
    /** Prahar driving the palette; -1 for Kabir, which has no hour. */
    val prahar: Int = 5,
) {
    val pool: List<Track> get() = selected?.tracks.orEmpty()
    val isSaved: Boolean get() = track != null && saved.any { it.videoId == track.videoId }
    val visibleCollections: List<Collection>
        get() = if (query.isBlank()) collections else collections.filter {
            it.title.contains(query, true) || it.subtitle.contains(query, true)
        }
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = CatalogRepository(app)
    private val prefs = Prefs(app)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var loaded: CatalogRepository.Loaded? = null

    init {
        viewModelScope.launch {
            val data = repo.load()
            loaded = data
            // Open on the prahar the clock is actually in — the whole premise.
            val nowId = CatalogRepository.currentPraharId(data.catalog.prahars)
            val here = data.prahars.firstOrNull { it.prahar == nowId } ?: data.prahars.firstOrNull()
            _state.value = _state.value.copy(
                loading = false,
                catalog = data.catalog,
                collections = data.prahars,
                selected = here,
                track = here?.tracks?.randomOrNull(),
                prahar = nowId,
            )
        }
        viewModelScope.launch {
            combine(prefs.saved, prefs.recent) { saved, recent -> saved to recent }
                .collect { (saved, recent) ->
                    _state.value = _state.value.copy(saved = saved, recent = recent)
                }
        }
    }

    fun setDimension(dimension: BrowseDimension) {
        val data = loaded ?: return
        val collections = when (dimension) {
            BrowseDimension.PRAHAR -> data.prahars
            BrowseDimension.RAGA -> data.ragas
            // A fresh order each visit, as on the web.
            BrowseDimension.ARTIST -> data.artists.shuffled()
            BrowseDimension.KABIR -> data.kabirStyles
        }
        _state.value = _state.value.copy(
            dimension = dimension,
            collections = collections,
            query = "",
        )
    }

    fun select(collection: Collection) {
        val pick = collection.tracks.randomOrNull()
        _state.value = _state.value.copy(
            selected = collection,
            track = pick,
            prahar = paletteFor(collection, pick),
        )
        pick?.let { remember(it) }
    }

    fun play(track: Track) {
        _state.value = _state.value.copy(
            track = track,
            prahar = paletteFor(_state.value.selected, track),
            playbackStuck = false,
        )
        remember(track)
    }

    /** Another pick from the same pool, avoiding an immediate repeat. */
    fun shuffle() {
        val pool = _state.value.pool
        if (pool.isEmpty()) return
        val current = _state.value.track?.videoId
        val next = if (pool.size == 1) pool.first() else {
            var candidate = pool.random()
            var guard = 0
            while (candidate.videoId == current && guard < 8) {
                candidate = pool.random(); guard++
            }
            candidate
        }
        play(next)
    }

    /** The player gave up after repeated failures. */
    fun onPlaybackStuck() {
        _state.value = _state.value.copy(playbackStuck = true)
    }

    /** Something actually played, so clear any stuck state. */
    fun onPlaybackStarted() {
        if (_state.value.playbackStuck) {
            _state.value = _state.value.copy(playbackStuck = false)
        }
    }

    fun setQuery(q: String) {
        _state.value = _state.value.copy(query = q)
    }

    fun toggleSaved() {
        val track = _state.value.track ?: return
        viewModelScope.launch { prefs.toggleSaved(track.toKeep()) }
    }

    /** Open something from Library — it may not be in the current pool. */
    fun playById(videoId: String) {
        val data = loaded ?: return
        val track = data.allTracks.firstOrNull { it.videoId == videoId } ?: return
        play(track)
    }

    private fun remember(track: Track) {
        viewModelScope.launch { prefs.remember(track.toKeep()) }
    }

    private fun paletteFor(collection: Collection?, track: Track?): Int {
        // Kabir has no hour, so fall back to the track's own prahar if it has
        // one, then to evening.
        val fromCollection = collection?.prahar ?: -1
        if (fromCollection >= 0) return fromCollection
        return track?.prahars?.firstOrNull() ?: 5
    }

    private fun Track.toKeep() = Keep(videoId = videoId, title = title, credit = credit)
}
