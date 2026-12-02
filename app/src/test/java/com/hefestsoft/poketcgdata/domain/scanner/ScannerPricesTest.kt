package com.hefestsoft.poketcgdata.domain.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScannerPricesTest {
    @Test fun addsDuplicatesAndKeepsCurrenciesAndMissingPricesSeparate() {
        val usd = ScannerMoney.from(1.25, "usd")!!
        val eur = ScannerMoney.from(2.5, "EUR")!!
        val cards = listOf(mapOf(PriceSource.PRICE_CHARTING to usd), mapOf(PriceSource.PRICE_CHARTING to usd),
            mapOf(PriceSource.PRICE_CHARTING to eur), emptyMap())
        val result = summarizeScannerPrices(cards, PriceSource.PRICE_CHARTING)
        assertEquals(3, result.available)
        assertEquals(4, result.total)
        assertEquals(listOf("EUR 2.50", "USD 2.50"), result.amounts.map { it.display() })
        assertEquals(0, summarizeScannerPrices(cards, PriceSource.TCG_PLAYER).available)
    }

    @Test fun rejectsInvalidValuesAndDoesNotInventCurrency() {
        assertNull(ScannerMoney.from(Double.NaN, "USD"))
        assertNull(ScannerMoney.from(-1.0, "USD"))
        assertNull(ScannerMoney.from(0.0, null))
    }
}
