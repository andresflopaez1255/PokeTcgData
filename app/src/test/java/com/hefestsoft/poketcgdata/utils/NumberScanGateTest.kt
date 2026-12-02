package com.hefestsoft.poketcgdata.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NumberScanGateTest {
    @Test fun confirmsMatchingReadingsEvenWhenAFrameIsMissed() {
        var now = 1000L
        val gate = NumberScanGate { now }
        assertNull(gate.observe("217" to "197"))
        now += 200
        assertNull(gate.observe(null))
        now += 200
        assertEquals(ScannedCardInfo(localId = "217", setTotal = "197"), gate.observe("217" to "197"))
    }

    @Test fun rejectsConflictingOrExpiredReadings() {
        var now = 1000L
        val gate = NumberScanGate { now }
        assertNull(gate.observe("217" to "197"))
        assertNull(gate.observe("218" to "197"))
        now += NumberScanGate.CONFIRM_WINDOW_MS + 1
        assertNull(gate.observe("218" to "197"))
        assertEquals(ScannedCardInfo(localId = "218", setTotal = "197"), gate.observe("218" to "197"))
    }
    @Test fun resetClearsPreviousReading() {
        val gate = NumberScanGate { 1000L }
        gate.observe("217" to "197")
        gate.reset()
        assertNull(gate.observe("217" to "197"))
    }
}
