package com.hefestsoft.poketcgdata.domain.scanner

import com.hefestsoft.poketcgdata.utils.ScannedCardInfo
import com.hefestsoft.poketcgdata.utils.normalizeLocalId
import com.hefestsoft.poketcgdata.data.dtos.CardResumeDto

/** Only a successful empty response permits trying the next query. */
internal suspend fun <T> lookupCodeFirst(
    scanned: ScannedCardInfo,
    search: suspend (String) -> List<T>
): List<T> {
    val code = scanned.fullCode ?: scanned.localId?.takeIf { it.isNotBlank() }
    if (!code.isNullOrBlank()) {
        val matches = search(code)
        if (matches.isNotEmpty()) return matches
    }
    val name = scanned.name?.trim().orEmpty()
    if (name.isNotEmpty()) {
        val matches = search(name)
        if (matches.isNotEmpty()) return matches
        val base = name.replace(Regex("""\s+ex$""", RegexOption.IGNORE_CASE), "").trim()
        if (base != name && base.isNotEmpty()) return search(base)
    }
    return emptyList()
}

/** Prioritize matching collector number, set and name without filtering alternatives. */
internal fun rankScannerCandidates(candidates: List<CardResumeDto>, scanned: ScannedCardInfo): List<CardResumeDto> {
    val targetLocalId = scanned.localId?.let(::normalizeLocalId)
    val targetTotal = scanned.setTotal?.let(::normalizeLocalId)
    val targetName = scanned.name?.trim()?.lowercase()
    val expectedSetId = SetCodeMapper.resolveTcgdexSetId(scanned.setCode)

    return candidates.distinctBy { it.id }.sortedByDescending { candidate ->
        var score = 0
        val candidateName = candidate.name.trim().lowercase()
        if (!targetLocalId.isNullOrBlank() && normalizeLocalId(candidate.localID).equals(targetLocalId, ignoreCase = true)) score += 50
        if (!targetTotal.isNullOrBlank() && candidate.set.total.toString() == targetTotal) score += 30
        if (expectedSetId != null && candidate.set.id.equals(expectedSetId, ignoreCase = true)) score += 40
        if (!targetName.isNullOrBlank()) {
            score += when {
                candidateName == targetName -> 40
                candidateName.contains(targetName) || targetName.contains(candidateName) -> 20
                else -> 0
            }
        }
        if (candidate.image.isNotBlank() && !candidate.image.startsWith("undefined")) score += 5
        score
    }.take(20)
}
