package com.hefestsoft.poketcgdata.data.scanner

import com.google.gson.Gson
import com.hefestsoft.poketcgdata.data.dtos.PriceChartingDto
import com.hefestsoft.poketcgdata.data.dtos.Pricing
import com.hefestsoft.poketcgdata.domain.scanner.PriceSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScannerPriceMapperTest {
    private val gson = Gson()

    @Test fun mapsAvailableProviderPricesAndPrefersNormalTcgPrice() {
        val pricing = gson.fromJson("""{
            "priceCharting":{"currentPrice":2.5,"currency":"USD"},
            "tcgplayer":{"unit":"USD","normal":{"marketPrice":0.23},"holofoil":{"marketPrice":0.90}},
            "cardmarket":{"unit":"EUR","avg":1.2,"avg-holo":2.4}
        }""", Pricing::class.java)
        val result = ScannerPriceMapper.map(pricing, null)
        assertEquals("USD 2.50", result[PriceSource.PRICE_CHARTING]?.display())
        assertEquals("USD 0.23", result[PriceSource.TCG_PLAYER]?.display())
        assertEquals("EUR 1.20", result[PriceSource.CARD_MARKET]?.display())
    }

    @Test fun handlesMissingPricesAndUsesDetailPriceWhenExternalHasNoValue() {
        val pricing = gson.fromJson("""{"priceCharting":{"currentPrice":3.0,"currency":"USD"}}""", Pricing::class.java)
        val external = gson.fromJson("""{"currentPrice":null,"currency":"EUR"}""", PriceChartingDto::class.java)
        val result = ScannerPriceMapper.map(pricing, external)
        assertEquals("USD 3.00", result[PriceSource.PRICE_CHARTING]?.display())
        assertEquals(1, result.size)
        assertTrue(ScannerPriceMapper.map(null, null).isEmpty())
    }

    @Test fun usesExternalPriceAndFallsBackToReverseHolofoil() {
        val pricing = gson.fromJson("""{
            "priceCharting":{"currentPrice":3.0,"currency":"USD"},
            "tcgplayer":{"unit":"USD","reverse-holofoil":{"marketPrice":0.17}},
            "cardmarket":{"unit":"EUR","avg":0,"avg-holo":2.4}
        }""", Pricing::class.java)
        val external = gson.fromJson("""{"currentPrice":4.5,"currency":"USD"}""", PriceChartingDto::class.java)
        val result = ScannerPriceMapper.map(pricing, external)
        assertEquals("USD 4.50", result[PriceSource.PRICE_CHARTING]?.display())
        assertEquals("USD 0.17", result[PriceSource.TCG_PLAYER]?.display())
        assertEquals("EUR 2.40", result[PriceSource.CARD_MARKET]?.display())
    }
}
