package com.hefestsoft.poketcgdata.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardScanAccumulatorTest {

    @Test
    fun fusesNameAndCodeAcrossDifferentFramesBeforeSearching() {
        var now = 1000L
        val accumulator = CardScanAccumulator { now }

        val first = accumulator.addReading(ScannedCardInfo(name = "Duskull"))
        assertEquals("Duskull", first.extractedName)
        assertNull(first.extractedCode)
        assertNull(first.readyToSearch)

        now += 200L
        val second = accumulator.addReading(ScannedCardInfo(localId = "035", setTotal = "131"))
        assertEquals("Duskull", second.extractedName)
        assertEquals("035/131", second.extractedCode)
        assertNull(second.readyToSearch)

        now += 200L
        val third = accumulator.addReading(ScannedCardInfo(name = "Duskull"))
        assertEquals(
            ScannedCardInfo(name = "Duskull", localId = "035", setTotal = "131"),
            third.readyToSearch
        )
    }

    @Test
    fun dispatchesStableCodeWhenNameIsMissing() {
        var now = 1000L
        val accumulator = CardScanAccumulator { now }

        repeat(4) {
            val state = accumulator.addReading(ScannedCardInfo(localId = "035", setTotal = "131"))
            assertEquals("035/131", state.extractedCode)
            if (it < 3) assertNull(state.readyToSearch)
            else assertEquals(ScannedCardInfo(localId = "035", setTotal = "131"), state.readyToSearch)
            now += 700L
        }
    }

    @Test
    fun requiresTwoConsistentNameReadingsBeforeCapture() {
        val accumulator = CardScanAccumulator { 1000L }
        assertFalse(accumulator.addReading(ScannedCardInfo(name = "game")).stableName)
        assertFalse(accumulator.addReading(ScannedCardInfo(name = "charizard ex")).stableName)
        assertTrue(accumulator.addReading(ScannedCardInfo(name = "charizard ex")).stableName)
    }

    @Test
    fun doesNotAutomaticallySearchByNameWhileLookingForCode() {
        var now = 1000L
        val accumulator = CardScanAccumulator { now }

        val first = accumulator.addReading(ScannedCardInfo(name = "Charizard ex"))
        assertNull(first.readyToSearch)

        now += 2000L
        assertNull(accumulator.addReading(ScannedCardInfo(name = "Charizard ex")).readyToSearch)
        now += 2000L
        assertNull(accumulator.addReading(ScannedCardInfo(name = "Charizard ex")).readyToSearch)
        now += 2100L
        val second = accumulator.addReading(ScannedCardInfo(name = "Charizard ex"))
        assertNull(second.readyToSearch)
    }
}
