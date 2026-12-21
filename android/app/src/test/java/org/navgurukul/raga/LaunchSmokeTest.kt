package org.navgurukul.raga

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Opens the app's first screen under Robolectric: no emulator, runs with the other unit tests.
 * Catches the "crashes on launch" and "first screen throws" kind of bug on every push.
 * It does not replace a check on a real phone (see the org playbook: tests on real devices).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class LaunchSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun firstScreenOpensAndDraws() {
        compose.waitForIdle()
        compose.onRoot().assertExists()
        compose.activityRule.scenario.onActivity { assertFalse(it.isFinishing) }
    }
}
