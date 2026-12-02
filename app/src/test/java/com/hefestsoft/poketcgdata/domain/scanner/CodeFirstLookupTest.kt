package com.hefestsoft.poketcgdata.domain.scanner

import com.hefestsoft.poketcgdata.utils.ScannedCardInfo
import com.hefestsoft.poketcgdata.data.dtos.CardResumeDto
import com.hefestsoft.poketcgdata.data.dtos.CardSetDto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CodeFirstLookupTest {
    private val scanned = ScannedCardInfo("Pidgeot ex", "217", "197")

    @Test fun codeMatchStopsNameSearch() = runBlocking {
        val calls = mutableListOf<String>()
        val matches = lookupCodeFirst(scanned) { q -> calls.add(q); listOf("found") }
        assertEquals(listOf("217/197"), calls)
        assertEquals(listOf("found"), matches)
    }
    @Test fun nameIsOnlyTriedAfterEmptyCodeResult() = runBlocking {
        val calls = mutableListOf<String>()
        val matches = lookupCodeFirst(scanned) { q -> calls.add(q); if (q == "Pidgeot ex") listOf("found") else emptyList() }
        assertEquals(listOf("217/197", "Pidgeot ex"), calls)
        assertEquals(listOf("found"), matches)
    }
    @Test fun errorIsNotTreatedAsNoMatch() {
        val calls = mutableListOf<String>()
        assertThrows(IllegalStateException::class.java) {
            runBlocking { lookupCodeFirst<String>(scanned) { q -> calls.add(q); error("network") } }
        }
        assertEquals(listOf("217/197"), calls)
    }
    @Test fun missingCodeUsesName() = runBlocking {
        val calls = mutableListOf<String>()
        lookupCodeFirst(ScannedCardInfo(name = "Pidgeot")) { q -> calls.add(q); listOf("found") }
        assertEquals(listOf("Pidgeot"), calls)
    }
    @Test fun preservesLeadingZerosInCompleteCode() = runBlocking {
        val calls = mutableListOf<String>()
        lookupCodeFirst(ScannedCardInfo(localId = "004", setTotal = "128")) { q -> calls.add(q); emptyList<String>() }
        assertEquals(listOf("004/128"), calls)
    }

    @Test fun ranksMatchingCodeAndSetAheadOfAlternativesAndRemovesDuplicates() {
        val matching = CardResumeDto("sv08.5-035", "35", "Duskull", "image.webp", "Common",
            CardSetDto("sv08.5", "Prismatic Evolutions", "", 131), "Pokemon")
        val alternative = matching.copy(id = "other-035", set = matching.set.copy(id = "other", total = 165))
        val scanned = ScannedCardInfo(localId = "035", setTotal = "131", setCode = "PRE")
        assertEquals(listOf(matching, alternative), rankScannerCandidates(listOf(alternative, matching, matching), scanned))
    }

    @Test fun limitsRankedCandidatesToTwenty() {
        val cards = (1..25).map { index ->
            CardResumeDto("set-$index", "$index", "Card", "", "", CardSetDto("set", "Set", "", 131), "")
        }
        assertEquals(20, rankScannerCandidates(cards, ScannedCardInfo(localId = "1", setTotal = "131")).size)
    }
}
