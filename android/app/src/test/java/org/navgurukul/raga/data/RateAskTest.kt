package org.navgurukul.raga.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RateAskTest {
    private fun ready() = RateAsk().opened().opened().opened().didSomething().didSomething()

    @Test fun staysQuietAtFirst() {
        assertFalse(RateAsk().shouldAsk)
        assertFalse(RateAsk().opened().opened().didSomething().didSomething().shouldAsk) // only 2 opens
        assertFalse(RateAsk().opened().opened().opened().didSomething().shouldAsk) // only 1 recording
    }

    @Test fun asksAfterThreeOpensAndTwoRecordings() {
        assertTrue(ready().shouldAsk)
    }

    @Test fun notNowWaitsFiveMoreOpens() {
        var a = ready().later()
        assertFalse(a.shouldAsk)
        repeat(4) { a = a.opened() }
        assertFalse(a.shouldAsk)
        assertTrue(a.opened().shouldAsk)
    }

    @Test fun stopsAfterTwoNotNows() {
        var a = ready().later()
        repeat(5) { a = a.opened() }
        a = a.later()
        repeat(20) { a = a.opened() }
        assertFalse(a.shouldAsk)
    }

    @Test fun neverAsksAfterRating() {
        assertFalse(ready().rate().shouldAsk)
    }
}
