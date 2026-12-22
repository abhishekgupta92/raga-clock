package org.navgurukul.raga.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "raga_clock")

/** A saved or recently-played entry: just enough to find the recording again. */
@Serializable
data class Keep(
    val videoId: String,
    val title: String,
    val credit: String,
)

/**
 * Saved items and recently played, on the device only.
 *
 * None of these lists is sent anywhere — see the privacy policy. The cap exists so the
 * recent list cannot grow without bound.
 */
class Prefs(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(Keep.serializer())

    val saved: Flow<List<Keep>> = context.dataStore.data.map { decode(it[KEY_SAVED]) }
    val recent: Flow<List<Keep>> = context.dataStore.data.map { decode(it[KEY_RECENT]) }

    /** "Screen-off only": keep pools to recordings that can play with the screen off. */
    val screenOffOnly: Flow<Boolean> = context.dataStore.data.map { it[KEY_SCREEN_OFF] ?: false }

    suspend fun setScreenOffOnly(on: Boolean) = context.dataStore.edit { it[KEY_SCREEN_OFF] = on }

    /** The quiet "Rate on Play" card: counts opens and recordings played, on the device only. */
    val rateAsk: Flow<RateAsk> = context.dataStore.data.map { readRate(it) }

    suspend fun updateRate(change: (RateAsk) -> RateAsk) = context.dataStore.edit { prefs ->
        val next = change(readRate(prefs))
        prefs[KEY_RATE_SESSIONS] = next.sessions
        prefs[KEY_RATE_DONE] = next.done
        prefs[KEY_RATE_RATED] = next.rated
        prefs[KEY_RATE_NOT_NOW] = next.notNow
        prefs[KEY_RATE_NEXT_AT] = next.nextAt
    }

    private fun readRate(p: Preferences) = RateAsk(
        sessions = p[KEY_RATE_SESSIONS] ?: 0,
        done = p[KEY_RATE_DONE] ?: 0,
        rated = p[KEY_RATE_RATED] ?: false,
        notNow = p[KEY_RATE_NOT_NOW] ?: 0,
        nextAt = p[KEY_RATE_NEXT_AT] ?: 0,
    )

    suspend fun remember(entry: Keep) = context.dataStore.edit { prefs ->
        val current = decode(prefs[KEY_RECENT])
        val next = (listOf(entry) + current.filterNot { it.videoId == entry.videoId })
            .take(RECENT_CAP)
        prefs[KEY_RECENT] = encode(next)
    }

    suspend fun toggleSaved(entry: Keep) = context.dataStore.edit { prefs ->
        val current = decode(prefs[KEY_SAVED])
        val next = if (current.any { it.videoId == entry.videoId }) {
            current.filterNot { it.videoId == entry.videoId }
        } else {
            listOf(entry) + current
        }
        prefs[KEY_SAVED] = encode(next)
    }

    private fun decode(raw: String?): List<Keep> = if (raw.isNullOrBlank()) {
        emptyList()
    } else {
        runCatching { json.decodeFromString(listSerializer, raw) }.getOrDefault(emptyList())
    }

    private fun encode(list: List<Keep>): String = json.encodeToString(listSerializer, list)

    companion object {
        private const val RECENT_CAP = 30
        private val KEY_SAVED = stringPreferencesKey("saved")
        private val KEY_RECENT = stringPreferencesKey("recent")
        private val KEY_SCREEN_OFF = booleanPreferencesKey("screen_off_only")
        private val KEY_RATE_SESSIONS = intPreferencesKey("rate_sessions")
        private val KEY_RATE_DONE = intPreferencesKey("rate_done")
        private val KEY_RATE_RATED = booleanPreferencesKey("rate_rated")
        private val KEY_RATE_NOT_NOW = intPreferencesKey("rate_not_now")
        private val KEY_RATE_NEXT_AT = intPreferencesKey("rate_next_at")
    }
}
