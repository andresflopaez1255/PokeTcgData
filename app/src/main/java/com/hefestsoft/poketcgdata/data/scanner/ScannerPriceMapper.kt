package com.hefestsoft.poketcgdata.data.scanner

import com.hefestsoft.poketcgdata.data.dtos.PriceChartingDto
import com.hefestsoft.poketcgdata.data.dtos.Pricing
import com.hefestsoft.poketcgdata.domain.scanner.PriceSource
import com.hefestsoft.poketcgdata.domain.scanner.ScannerMoney

/** Convert provider responses into the scanner's monetary values. */
internal object ScannerPriceMapper {
    fun map(pricing: Pricing?, priceCharting: PriceChartingDto?): Map<PriceSource, ScannerMoney> {
        val prices = linkedMapOf<PriceSource, ScannerMoney>()
        val pc = priceCharting?.takeIf { it.currentPrice != null } ?: pricing?.priceCharting
        ScannerMoney.from(pc?.currentPrice, pc?.currency)?.let { prices[PriceSource.PRICE_CHARTING] = it }

        val tcg = pricing?.tcgplayer
        val marketPrice = tcg?.normal?.marketPrice ?: tcg?.holofoil?.marketPrice ?: tcg?.reverseHolofoil?.marketPrice
        ScannerMoney.from(marketPrice, tcg?.unit)?.let { prices[PriceSource.TCG_PLAYER] = it }

        pricing?.cardmarket?.let { cardmarket ->
            val average = when {
                cardmarket.avg > 0.0 -> cardmarket.avg
                cardmarket.avgHolo > 0.0 -> cardmarket.avgHolo
                else -> null
            }
            ScannerMoney.from(average, cardmarket.unit)?.let { prices[PriceSource.CARD_MARKET] = it }
        }
        return prices
    }
}
