package org.navgurukul.raga

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.navgurukul.raga.data.Catalog
import org.navgurukul.raga.data.CatalogRepository
import org.navgurukul.raga.data.Collection
import org.navgurukul.raga.data.Keep
import org.navgurukul.raga.data.Prefs
import org.navgurukul.raga.data.RateAsk
import org.navgurukul.raga.data.Track
import org.navgurukul.raga.player.AudioState
import org.navgurukul.raga.player.OpenAudioPlayer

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
    /** The background player, for openly licensed recordings. */
    val audio: AudioState = AudioState(),
    /** Keep pools to recordings that carry on with the screen off. */
    val screenOffOnly: Boolean = false,
    /** Whether to show the quiet "Rate on Play" card. */
    val askForRating: Boolean = false,
) {
    /** Everything in the selected collection, whatever the filter says. */
    val fullPool: List<Track> get() = selected?.tracks.orEmpty()

    /** How many in this collection can play with the screen off. */
    val screenOffCount: Int get() = fullPool.count { it.isOpenAudio }

    /**
     * What Shuffle draws from. With "Screen-off only" on, just the open
     * recordings — unless this collection has none, when the filter would
     * leave nothing to play and so is ignored.
     */
    val pool: List<Track>
        get() = if (screenOffOnly && screenOffCount > 0) fullPool.filter { it.isOpenAudio } else fullPool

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

    private val audio = OpenAudioPlayer(
        context = app,
        scope = viewModelScope,
        onAdvanced = ::onAudioAdvanced,
        onFailed = { onPlaybackStuck() },
    )

    init {
        viewModelScope.launch {
            val data = repo.load()
            loaded = data
            // Open on the prahar the clock is actually in — the whole premise.
            val nowId = CatalogRepository.currentPraharId(data.catalog.prahars)
            val here = data.prahars.firstOrNull { it.prahar == nowId } ?: data.prahars.firstOrNull()
            _state.update {
                it.copy(
                    loading = false,
                    catalog = data.catalog,
                    collections = data.prahars,
                    selected = here,
                    track = it.copy(selected = here).pool.randomOrNull(),
                    prahar = nowId,
                )
            }

            // Only now that there is a catalogue to look tracks up in.
            audio.onConnected = { currentId, playing ->
                val already = currentId?.let { id -> data.allTracks.firstOrNull { it.videoId == id } }
                if (already != null && playing) {
                    // Reopened while the music played on with the screen off:
                    // show what is playing rather than starting something else.
                    _state.update {
                        it.copy(track = already, prahar = paletteFor(it.selected, already))
                    }
                } else {
                    _state.value.track?.let { start(it) }
                }
            }
            audio.connect()
        }
        viewModelScope.launch {
            combine(prefs.saved, prefs.recent, prefs.screenOffOnly) { saved, recent, off ->
                Triple(saved, recent, off)
            }.collect { (saved, recent, off) ->
                _state.update { it.copy(saved = saved, recent = recent, screenOffOnly = off) }
            }
        }
        viewModelScope.launch {
            // One open per launch, counted before the card's state is read.
            prefs.updateRate { it.opened() }
            prefs.rateAsk.collect { r -> _state.update { it.copy(askForRating = r.shouldAsk) } }
        }
        viewModelScope.launch {
            audio.state.collect { a -> _state.update { it.copy(audio = a) } }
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
        _state.update {
            it.copy(
                dimension = dimension,
                collections = collections,
                query = "",
            )
        }
    }

    fun select(collection: Collection) {
        _state.update { it.copy(selected = collection) }
        Analytics.event(getApplication<Application>(), "collection_opened", "group" to _state.value.dimension.name.lowercase())
        _state.value.pool.randomOrNull()?.let(::play)
    }

    fun play(track: Track) {
        _state.update {
            it.copy(
                track = track,
                prahar = paletteFor(it.selected, track),
                playbackStuck = false,
            )
        }
        start(track)
        remember(track)
    }

    /**
     * Routes a recording to the player that is allowed to play it: the
     * background service for open audio, the on-screen YouTube stage for the
     * rest (which needs nothing from here — it plays whatever [UiState.track]
     * is). Never both at once.
     */
    private fun start(track: Track) {
        if (track.isOpenAudio) {
            // Carry on through the pool's other open recordings, so a raga
            // left playing with the screen off keeps going.
            val rest = _state.value.fullPool.filter { it.isOpenAudio && it.videoId != track.videoId }
            audio.play(track, rest.shuffled())
        } else {
            audio.pause()
        }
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

    fun toggleAudio() = audio.toggle()

    fun seekAudio(ms: Long) = audio.seekTo(ms)

    fun setScreenOffOnly(on: Boolean) {
        _state.update { it.copy(screenOffOnly = on) }
        viewModelScope.launch { prefs.setScreenOffOnly(on) }
        // Turning it on while a YouTube recording plays: switch to one that
        // can carry on with the screen off, which is what was just asked for.
        val s = _state.value
        if (on && s.track?.isOpenAudio == false && s.screenOffCount > 0) shuffle()
    }

    /** The service moved on by itself: a recording ended, or Next on the lock screen. */
    private fun onAudioAdvanced(id: String) {
        val track = loaded?.allTracks?.firstOrNull { it.videoId == id } ?: return
        if (track.videoId == _state.value.track?.videoId) return
        _state.update { it.copy(track = track, prahar = paletteFor(it.selected, track)) }
        remember(track)
    }

    /** The player gave up after repeated failures. */
    fun onPlaybackStuck() {
        if (!_state.value.playbackStuck) _state.value.track?.let { count("playback_failed", it) }
        _state.update { it.copy(playbackStuck = true) }
    }

    /** Something actually played, so clear any stuck state. */
    fun onPlaybackStarted() {
        if (_state.value.playbackStuck) {
            _state.update { it.copy(playbackStuck = false) }
        }
    }

    /** "Rate on Play" tapped: never ask again. */
    fun rateTapped() {
        viewModelScope.launch { prefs.updateRate { it.rate() } }
    }

    /** "Not now": wait five more opens. */
    fun rateLater() {
        viewModelScope.launch { prefs.updateRate { it.later() } }
    }

    fun setQuery(q: String) {
        _state.update { it.copy(query = q) }
    }

    fun toggleSaved() {
        val track = _state.value.track ?: return
        if (!_state.value.isSaved) count("recording_saved", track)
        viewModelScope.launch { prefs.toggleSaved(track.toKeep()) }
    }

    /** The share sheet was opened for [track]. */
    fun onShared(track: Track) = count("recording_shared", track)

    /** An anonymous count that says only where the recording comes from, never which one it is. */
    private fun count(event: String, track: Track) {
        Analytics.event(getApplication<Application>(), event, "source" to if (track.isOpenAudio) "archive" else "youtube")
    }

    /** Open something from Library — it may not be in the current pool. */
    fun playById(videoId: String) {
        val data = loaded ?: return
        val track = data.allTracks.firstOrNull { it.videoId == videoId } ?: return
        play(track)
    }

    override fun onCleared() {
        // Only the controller goes: the service keeps playing if it was.
        audio.release()
    }

    private fun remember(track: Track) {
        count("recording_played", track)
        viewModelScope.launch {
            prefs.remember(track.toKeep())
            prefs.updateRate { it.didSomething() }
        }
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
