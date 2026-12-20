package org.navgurukul.raga.data

/**
 * When to show the quiet "Rate on Play" card under the recording. Never a pop-up, never in the middle of listening.
 * Asks only after the app has been opened a few times and has really played music (recordings started).
 * "Not now" waits a few more opens; after two "Not now"s, or once they tap Rate, it never asks again.
 */
data class RateAsk(
    val sessions: Int = 0,      // times the app was opened
    val done: Int = 0,          // recordings played
    val rated: Boolean = false, // tapped "Rate on Play"
    val notNow: Int = 0,        // times they said "Not now"
    val nextAt: Int = 0,        // don't ask again before this many sessions
) {
    val shouldAsk: Boolean
        get() = !rated && notNow < MAX_NOT_NOW && sessions >= MIN_SESSIONS && done >= MIN_DONE && sessions >= nextAt

    fun opened() = copy(sessions = sessions + 1)
    fun didSomething() = copy(done = done + 1)
    fun rate() = copy(rated = true)
    fun later() = copy(notNow = notNow + 1, nextAt = sessions + WAIT_SESSIONS)

    companion object {
        const val MIN_SESSIONS = 3
        const val MIN_DONE = 2
        const val WAIT_SESSIONS = 5
        const val MAX_NOT_NOW = 2
    }
}
