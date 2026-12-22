package org.navgurukul.raga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsTest {
    @Test fun onlyNumbersAndFixedWordsAreSent() {
        val word = Analytics.WORDS.first()
        assertEquals(
            mapOf("count" to 3, "kind" to word),
            Analytics.allowed(mapOf("count" to 3, "kind" to word, "title" to "Raga Yaman", "long" to 1.5)),
        )
    }

    @Test fun eventNamesSuitGoogleAnalytics() {
        val reserved = setOf("session_start", "first_open", "app_open", "screen_view", "user_engagement", "app_remove", "app_update")
        Analytics.EVENTS.forEach {
            assertTrue(it, Regex("[a-z][a-z_]{0,39}").matches(it))
            assertTrue(it, it !in reserved && !it.startsWith("firebase_") && !it.startsWith("google_") && !it.startsWith("ga_"))
        }
    }
}
