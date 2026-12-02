package com.hefestsoft.poketcgdata.domain.scanner

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

enum class PriceSource(val label: String) {
    PRICE_CHARTING("PriceCharting"), TCG_PLAYER("TCGPlayer"), CARD_MARKET("Cardmarket")
}

data class ScannerMoney(val amount: BigDecimal, val currency: String) {
    fun display(): String = "$currency ${amount.setScale(2, RoundingMode.HALF_UP).toPlainString()}"

    companion object {
        fun from(value: Double?, currency: String?): ScannerMoney? {
            if (value == null || !value.isFinite() || value < 0) return null
            val unit = currency?.trim()?.uppercase(Locale.ROOT).takeUnless { it.isNullOrEmpty() } ?: return null
            return ScannerMoney(BigDecimal.valueOf(value), unit)
        }
    }
}

data class ScannerPriceSummary(val amounts: List<ScannerMoney>, val available: Int, val total: Int)

fun summarizeScannerPrices(cards: List<Map<PriceSource, ScannerMoney>>, source: PriceSource): ScannerPriceSummary {
    val available = cards.mapNotNull { it[source] }
    val amounts = available.groupBy { it.currency }.toSortedMap().map { (currency, values) ->
        ScannerMoney(values.fold(BigDecimal.ZERO) { total, price -> total + price.amount }, currency)
    }
    return ScannerPriceSummary(amounts, available.size, cards.size)
}

