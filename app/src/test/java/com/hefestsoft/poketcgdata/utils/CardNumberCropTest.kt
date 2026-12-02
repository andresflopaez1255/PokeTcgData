package com.hefestsoft.poketcgdata.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CardNumberCropTest {
    @Test fun cropStaysWithinImage() {
        assertEquals(0, CardNumberCrop.top(1))
        assertEquals(550, CardNumberCrop.top(1000))
        assertEquals(0, CardNumberCrop.footerTop(1))
        assertEquals(740, CardNumberCrop.footerTop(1000))
    }
    @Test fun usesCropWhenFullImageHasNoNumber() {
        assertEquals(ScannedCardInfo("Pidgeot ex", "217", "197"),
            mergeCardNumbers(ScannedCardInfo("Pidgeot ex"), listOf("217" to "197")))
        assertEquals(ScannedCardInfo(localId = "217", setTotal = "197"),
            mergeCardNumbers(null, listOf("217" to "197")))
        assertNull(mergeCardNumbers(null, emptyList()))
    }
    @Test fun requiresAgreementBeforeSkippingTheSecondCrop() {
        val original = ScannedCardInfo("Pidgeot", "217", "197")
        assertTrue(corroboratesFullCode(original, "217" to "197"))
        assertFalse(corroboratesFullCode(original, "17" to "197"))
        assertFalse(corroboratesFullCode(null, "217" to "197"))
    }
    @Test fun rejectsAnUncorroboratedConflict() {
        val full = ScannedCardInfo("Pidgeot", "217", "197")
        assertEquals(ScannedCardInfo("Pidgeot"), mergeCardNumbers(full, listOf("17" to "197")))
        assertEquals(full, mergeCardNumbers(full, listOf("217" to "197", "17" to "197")))
    }
}
