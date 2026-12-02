package com.hefestsoft.poketcgdata.utils

import java.util.Locale

data class CardScanBufferState(
    val extractedName: String? = null,
    val extractedCode: String? = null,
    val readyToSearch: ScannedCardInfo? = null,
    val stableName: Boolean = false
)

/**
 * Buffers live OCR readings across camera frames so that card name and card code
 * are extracted and fused before dispatching an API lookup.
 */
class CardScanAccumulator(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class NameVote(
        var display: String,
        var count: Int,
        var lastSeenMs: Long
    )

    private data class CodeVote(
        val localId: String,
        val setTotal: String,
        var count: Int,
        var lastSeenMs: Long
    )

    private val nameVotes = mutableMapOf<String, NameVote>()
    private val codeVotes = mutableMapOf<String, CodeVote>()
    private var sessionStartMs: Long = 0L
    private var bothAvailableSinceMs: Long = 0L

    fun addReading(reading: ScannedCardInfo): CardScanBufferState {
        val now = clockMs()
        pruneStaleVotes(now)

        if (sessionStartMs == 0L) {
            sessionStartMs = now
        }

        val cleanName = reading.name?.trim()?.takeIf { it.isNotBlank() }
        if (cleanName != null) {
            val key = cleanName.lowercase(Locale.ROOT)
            val existing = nameVotes[key]
            if (existing != null) {
                existing.display = cleanName
                existing.count += 1
                existing.lastSeenMs = now
            } else {
                nameVotes[key] = NameVote(display = cleanName, count = 1, lastSeenMs = now)
            }
        }

        val cleanLocalId = reading.localId?.trim()?.takeIf { it.isNotBlank() }
        val cleanSetTotal = reading.setTotal?.trim()?.takeIf { it.isNotBlank() }
        if (cleanLocalId != null && cleanSetTotal != null) {
            val codeKey = "$cleanLocalId/$cleanSetTotal"
            val existing = codeVotes[codeKey]
            if (existing != null) {
                existing.count += 1
                existing.lastSeenMs = now
            } else {
                codeVotes[codeKey] = CodeVote(
                    localId = cleanLocalId,
                    setTotal = cleanSetTotal,
                    count = 1,
                    lastSeenMs = now
                )
            }
        }

        val bestName = nameVotes.values
            .maxWithOrNull(compareBy<NameVote> { it.count }.thenBy { it.lastSeenMs })
        val bestCode = codeVotes.values
            .maxWithOrNull(compareBy<CodeVote> { it.count }.thenBy { it.lastSeenMs })

        if (bestName != null && bestCode != null) {
            if (bothAvailableSinceMs == 0L) {
                bothAvailableSinceMs = now
            }
            val confirmedBoth = (bestName.count >= 2 && bestCode.count >= 1) ||
                (bestCode.count >= 2 && bestName.count >= 1) ||
                (now - bothAvailableSinceMs) >= BOTH_STABILIZE_MS

            val ready = if (confirmedBoth) {
                ScannedCardInfo(
                    name = bestName.display,
                    localId = bestCode.localId,
                    setTotal = bestCode.setTotal
                )
            } else {
                null
            }

            return CardScanBufferState(
                extractedName = bestName.display,
                extractedCode = "${bestCode.localId}/${bestCode.setTotal}",
                readyToSearch = ready,
                stableName = bestName.count >= 2
            )
        }

        bothAvailableSinceMs = 0L

        if (bestName != null) {
            // A live name alone must not interrupt the camera before a code is read.
            // The user can capture a photo or explicitly search the name.
            return CardScanBufferState(extractedName = bestName.display, stableName = bestName.count >= 2)
        }

        if (bestCode != null) {
            return CardScanBufferState(
                extractedName = null,
                extractedCode = "${bestCode.localId}/${bestCode.setTotal}",
                readyToSearch = if (bestCode.count >= 2 && (now - sessionStartMs) >= CODE_ONLY_FALLBACK_MS) {
                    ScannedCardInfo(localId = bestCode.localId, setTotal = bestCode.setTotal)
                } else null
            )
        }

        return CardScanBufferState()
    }

    fun reset() {
        nameVotes.clear()
        codeVotes.clear()
        sessionStartMs = 0L
        bothAvailableSinceMs = 0L
    }

    private fun pruneStaleVotes(now: Long) {
        nameVotes.entries.removeIf { (_, vote) -> (now - vote.lastSeenMs) > STALE_WINDOW_MS }
        codeVotes.entries.removeIf { (_, vote) -> (now - vote.lastSeenMs) > STALE_WINDOW_MS }
        if (nameVotes.isEmpty() && codeVotes.isEmpty()) {
            sessionStartMs = 0L
            bothAvailableSinceMs = 0L
        }
    }

    companion object {
        internal const val STALE_WINDOW_MS = 2800L
        internal const val BOTH_STABILIZE_MS = 350L
        internal const val CODE_ONLY_FALLBACK_MS = 2000L
    }
}
