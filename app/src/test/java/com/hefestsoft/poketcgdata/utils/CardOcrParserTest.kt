package com.hefestsoft.poketcgdata.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CardOcrParserTest {

    @Test
    fun extractCodePair_parsesStandardAndOcrConfusedCardNumbers() {
        assertEquals("035" to "131", CardOcrParser.extractCodePair("PRE EN 035/131"))
        assertEquals("035" to "131", CardOcrParser.extractCodePair("EN035/131"))
        assertEquals("035" to "131", CardOcrParser.extractCodePair("ES035\\131"))
        assertEquals("035" to "131", CardOcrParser.extractCodePair("O35 / l3l"))
        assertEquals("199" to "165", CardOcrParser.extractCodePair("MEW EN 199/165"))
        assertEquals("gg01" to "gg70", CardOcrParser.extractCodePair("GG01/GG70"))
        assertEquals("035" to "131", CardOcrParser.extractCodePair("PRE EN 035 131"))
        assertEquals("035" to "131", CardOcrParser.extractCodePair("PRE EN 0351131"))
        assertEquals("055" to "131", CardOcrParser.extractCodePair("0S5/131"))
        assertEquals("035" to "131", CardOcrParser.extractCodePair("1/2 damage\nPRE EN 035/131"))
        assertEquals("035" to "131", CardOcrParser.extractCodePair("035 131", allowSpaceSeparatedPair = true))
        assertEquals("035" to "131", CardOcrParser.extractCodePair("035-131", allowSpaceSeparatedPair = true))
        assertNull(CardOcrParser.extractCodePair("035 131", allowSpaceSeparatedPair = false))
        assertEquals("PRE", CardOcrParser.extractSetCode("PRE EN 035/131"))
        assertEquals("MEW", CardOcrParser.extractSetCode("MEW ES 199/165"))
    }

    @Test
    fun infersExOnlyFromExplicitCardRule() {
        assertEquals("pidgeot ex", CardOcrParser.inferExName("Pidgeot", "Pokémon ex rule"))
        assertEquals("pidgeot ex", CardOcrParser.inferExName("Pidgeotex", "Pokémon ex rule"))
        assertEquals("pidgeot ex", CardOcrParser.inferExName("Pidgeot ex", "Regla de los Pokémon ex"))
        assertEquals("pidgeot", CardOcrParser.inferExName("Pidgeot", "Quick Search"))
        assertNull(CardOcrParser.inferExName(null, "Pokémon ex rule"))
        assertEquals("217" to "197", CardOcrParser.extractCodePair("OBF EN 217/197"))
    }

    @Test
    fun cleanCandidateLine_removesEnglishAndSpanishHpAndStagePrefixes() {
        assertEquals("duskull", CardOcrParser.cleanCandidateLine("Duskull 60 "))
        assertEquals("duskull", CardOcrParser.cleanCandidateLine("Duskull HP 60"))
        assertEquals("duskull", CardOcrParser.cleanCandidateLine("BÁSICO Duskull PS 60"))
        assertEquals("charizard ex", CardOcrParser.cleanCandidateLine("STAGE 2 Charizard ex 330 HP"))
        assertEquals("pidgeot ex", CardOcrParser.cleanCandidateLine("Pidgeot ex280 ex"))
        assertEquals("pidgeot ex", CardOcrParser.cleanCandidateLine("Pidgeot ex280"))
        assertEquals("porygon2", CardOcrParser.cleanCandidateLine("Porygon2"))
        assertNull(CardOcrParser.cleanCandidateLine("GAME"))
        assertNull(CardOcrParser.cleanCandidateLine("© 2023 Pokémon / Nintendo / Creatures / GAME FREAK"))
        assertNull(CardOcrParser.cleanCandidateLine("Game Freak"))
        assertEquals("charizard ex", CardOcrParser.cleanCandidateLine("CHARIZARD EX HP 330"))
        assertNull(CardOcrParser.cleanCandidateLine("BÁSICO"))
        assertNull(CardOcrParser.cleanCandidateLine("035/131"))
    }
}
