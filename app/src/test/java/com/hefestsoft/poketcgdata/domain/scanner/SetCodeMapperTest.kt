package com.hefestsoft.poketcgdata.domain.scanner

import com.hefestsoft.poketcgdata.data.dtos.CardResumeDto
import com.hefestsoft.poketcgdata.data.dtos.CardSetDto
import com.hefestsoft.poketcgdata.utils.ScannedCardInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetCodeMapperTest {

    @Test
    fun detectsExactSingleMatchByCodeAndTotalOrSet() {
        val duskull = CardResumeDto(
            id = "sv08.5-035",
            localID = "035",
            name = "Duskull",
            image = "https://assets.tcgdex.net/en/sv/sv08.5/035/high.webp",
            rarity = "Common",
            set = CardSetDto(id = "sv08.5", name = "Prismatic Evolutions", symbol = "", total = 131),
            category = "Pokemon"
        )
        assertTrue(SetCodeMapper.isExactSingleMatch(listOf(duskull), ScannedCardInfo("Duskull", "35", "131")))
        assertTrue(SetCodeMapper.isExactSingleMatch(listOf(duskull), ScannedCardInfo(localId = "035", setCode = "PRE")))
        assertFalse(SetCodeMapper.isExactSingleMatch(listOf(duskull), ScannedCardInfo("Duskull", "035", "165")))
        assertFalse(SetCodeMapper.isExactSingleMatch(listOf(duskull, duskull.copy(id = "other")), ScannedCardInfo("Duskull", "035", "131")))
    }
}
