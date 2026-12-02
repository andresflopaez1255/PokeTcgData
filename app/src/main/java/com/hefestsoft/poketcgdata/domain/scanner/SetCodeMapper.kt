package com.hefestsoft.poketcgdata.domain.scanner

import com.hefestsoft.poketcgdata.data.dtos.CardResumeDto
import com.hefestsoft.poketcgdata.utils.ScannedCardInfo
import com.hefestsoft.poketcgdata.utils.normalizeLocalId
import java.util.Locale

internal object SetCodeMapper {

    private val PRINTED_SET_TO_TCGDEX_ID = mapOf(
        "SVI" to "sv01",
        "SVP" to "svp",
        "SVE" to "sve",
        "PAL" to "sv02",
        "OBF" to "sv03",
        "MEW" to "sv03.5",
        "PAR" to "sv04",
        "PAF" to "sv04.5",
        "TEF" to "sv05",
        "TWM" to "sv06",
        "SFA" to "sv06.5",
        "SCR" to "sv07",
        "SSP" to "sv08",
        "PRE" to "sv08.5",
        "JTG" to "sv09",
        "DRI" to "sv10",
        "WHT" to "sv10.5w",
        "BLK" to "sv10.5b",
        "MEG" to "me01",
        "MEP" to "mep",
        "MEE" to "mee",
        "PFL" to "me02",
        "ASC" to "me02.5"
    )

    fun resolveTcgdexSetId(printedCode: String?): String? {
        val clean = printedCode?.trim()?.uppercase(Locale.ROOT) ?: return null
        return PRINTED_SET_TO_TCGDEX_ID[clean]
    }

    fun isExactSingleMatch(candidates: List<CardResumeDto>, scanned: ScannedCardInfo): Boolean {
        if (candidates.size != 1) return false
        val candidate = candidates.first()
        val targetLocal = scanned.localId?.let { normalizeLocalId(it) } ?: return false
        val candidateLocal = normalizeLocalId(candidate.localID)
        if (!candidateLocal.equals(targetLocal, ignoreCase = true)) return false

        val targetTotal = scanned.setTotal?.let { normalizeLocalId(it) }
        if (!targetTotal.isNullOrBlank() && candidate.set.total.toString() == targetTotal) {
            return true
        }
        val expectedSetId = resolveTcgdexSetId(scanned.setCode)
        return expectedSetId != null && candidate.set.id.equals(expectedSetId, ignoreCase = true)
    }
}
