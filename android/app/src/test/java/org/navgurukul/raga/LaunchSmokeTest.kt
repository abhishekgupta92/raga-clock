package org.navgurukul.raga

import android.app.Application
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.media3.session.MediaSessionService
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Opens the app's first screen under Robolectric: no emulator, runs with the other unit tests.
 * Catches the "crashes on launch" and "first screen throws" kind of bug on every push.
 * It does not replace a check on a real phone: the emulator smoke run and Test Lab do that.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class LaunchSmokeTest {
    @Before fun noPlaybackServiceUnderRobolectric() {
        // Robolectric hands a bound service a null binder, which Media3's controller can't take. Refusing the bind
        // makes the controller fail quietly, like on a phone where the service isn't up yet.
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .declareActionUnbindable(MediaSessionService.SERVICE_INTERFACE)
    }

    @Test fun firstScreenOpensAndDraws() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            scenario.onActivity { assertFalse(it.isFinishing) }
        }
    }
}
