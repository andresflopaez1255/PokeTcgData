package com.hefestsoft.poketcgdata.utils

import android.graphics.Rect
import com.google.mlkit.vision.text.Text
import java.util.Locale

data class ScannedCardInfo(
    val name: String? = null,
    val localId: String? = null,
    val setTotal: String? = null,
    val setCode: String? = null
) {
    val fullCode: String?
        get() = if (!localId.isNullOrBlank() && !setTotal.isNullOrBlank()) {
            "$localId/$setTotal"
        } else {
            null
        }

    fun displayLabel(): String {
        val code = fullCode ?: localId
        return when {
            !name.isNullOrBlank() && !code.isNullOrBlank() -> "$name ($code)"
            !name.isNullOrBlank() -> name
            !code.isNullOrBlank() -> code
            else -> ""
        }
    }
}

object CardOcrParser {

    private val CARD_NUMBER_REGEX = Regex("""([A-Za-z]{0,4}[0-9oilsbzOILSBZ]{1,3})\s*[/|\\]\s*([A-Za-z]{0,4}[0-9oilsbzOILSBZ]{1,3})""")
    private val SET_LANG_SPACE_CODE_REGEX = Regex(
        """\b([A-Z0-9]{3})\s+(?:EN|ES|FR|DE|IT|PT)\s+([0-9oilsbzOILSBZ]{2,3})\s+([0-9oilsbzOILSBZ]{2,3})\b"""
    )
    private val MASK_SPACE_CODE_REGEX = Regex(
        """(?<![A-Za-z0-9])([0-9oilsbzOILSBZ]{2,3})\s*[.\-· ]\s*([0-9oilsbzOILSBZ]{2,3})(?![A-Za-z0-9])"""
    )
    private val MERGED_SLASH_CODE_REGEX = Regex(
        """(?<![A-Za-z0-9])([0-9oilsbzOILSBZ]{3})[1ilI|]([0-9oilsbzOILSBZ]{2,3})(?![A-Za-z0-9])"""
    )
    private val SET_CODE_WITH_LANG_REGEX = Regex(
        """\b([A-Z]{2,3}|[A-Z]{2}\d)\s*(?:EN|ES|FR|DE|IT|PT)\b"""
    )
    private val KNOWN_SET_CODES = setOf(
        "SVI", "SVP", "SVE", "PAL", "OBF", "MEW", "PAR", "PAF",
        "TEF", "TWM", "SFA", "SCR", "SSP", "PRE", "JTG", "DRI",
        "WHT", "BLK", "MEG", "MEP", "MEE", "PFL", "ASC"
    )
    private val HP_REGEX = Regex("""\b(?:HP|PS)\s*\d+\b|\b\d+\s*(?:HP|PS)\b""", RegexOption.IGNORE_CASE)
    private val EX_WITH_HP_REGEX = Regex("""\bex\s*(?:hp|ps)?\s*\d{2,3}\b""", RegexOption.IGNORE_CASE)
    private val DUPLICATE_EX_REGEX = Regex("""(?:\s+ex){2,}\s*$""", RegexOption.IGNORE_CASE)
    private val TRAILING_HP_DIGITS_REGEX = Regex("""\s+\d{2,3}\s*$""")
    private val LEADING_STAGE_REGEX = Regex(
        """^(?:BASIC|BASICO|BÁSICO|STAGE\s*[12]|FASE\s*[12])\s+""",
        RegexOption.IGNORE_CASE
    )
    private val LEVEL_REGEX = Regex("""\b(?:LV|NV)\.?\s*\d+\b""", RegexOption.IGNORE_CASE)
    private val ATTACHED_LANG_PREFIXES = setOf("en", "es", "fr", "de", "it", "pt")
    private val ALLOWED_ALPHANUM_PREFIXES = setOf("gg", "tg", "sv", "rc", "sh", "bw", "xy", "sm", "h")
    private val NON_NAME_PREFIXES = setOf(
        "BASIC", "BASICO", "BÁSICO",
        "STAGE 1", "STAGE 2", "FASE 1", "FASE 2",
        "TRAINER", "ENTRENADOR",
        "ITEM", "OBJETO",
        "SUPPORTER", "PARTIDARIO",
        "STADIUM", "ESTADIO",
        "TOOL", "HERRAMIENTA",
        "POKEMON TOOL", "POKÉMON TOOL", "HERRAMIENTA POKEMON", "HERRAMIENTA POKÉMON",
        "ENERGY", "ENERGIA", "ENERGÍA",
        "EVOLVES FROM", "EVOLUCIONA DE",
        "PUT ONTO", "PON SOBRE",
        "ABILITY", "HABILIDAD",
        "ACE SPEC",
        "TERA",
        "GAME", "GAMES", "GAME FREAK", "NINTENDO", "CREATURES", "POKÉMON", "POKEMON",
        "HP", "PS"
    )

    fun parse(visionText: Text, guideRect: Rect? = null): ScannedCardInfo? {
        val fullLines = visionText.textBlocks.flatMap { it.lines }
        if (fullLines.isEmpty()) return null

        val guideLines = if (guideRect == null || guideRect.isEmpty) {
            fullLines
        } else {
            fullLines.filter { line ->
                val box = line.boundingBox
                box != null && Rect.intersects(guideRect, box)
            }
        }

        if (guideLines.isEmpty()) return null

        val referenceTop = guideRect?.top ?: guideLines.minOf { it.boundingBox?.top ?: 0 }
        val referenceBottom = guideRect?.bottom ?: guideLines.maxOf { it.boundingBox?.bottom ?: 0 }
        val referenceHeight = referenceBottom - referenceTop
        val upperCutOff = referenceTop + (referenceHeight * 0.45f)
        val lowerCutOff = referenceTop + (referenceHeight * 0.55f)

        // Prioritize lines closest to the bottom edge where the collector number lives.
        val lowerLines = guideLines
            .filter { line ->
                val box = line.boundingBox ?: return@filter false
                box.centerY() >= lowerCutOff
            }
            .sortedByDescending { it.boundingBox?.bottom ?: 0 }

        val codePair = lowerLines.firstNotNullOfOrNull { extractCodePair(it.text) }
            ?: guideLines.sortedByDescending { it.boundingBox?.bottom ?: 0 }
                .firstNotNullOfOrNull { extractCodePair(it.text) }
            ?: fullLines.sortedByDescending { it.boundingBox?.bottom ?: 0 }
                .firstNotNullOfOrNull { extractCodePair(it.text) }
            ?: extractCodePair(visionText.text)

        val lowerText = lowerLines.joinToString("\n") { it.text }
        val setCode = extractSetCode(lowerText) ?: extractSetCode(visionText.text)

        val localId = codePair?.first
        val setTotal = codePair?.second

        val bestName = findBestName(guideLines, upperCutOff)
            ?: if (guideRect == null && guideLines.size != fullLines.size) {
                val fullTop = fullLines.minOf { it.boundingBox?.top ?: 0 }
                val fullBottom = fullLines.maxOf { it.boundingBox?.bottom ?: 0 }
                findBestName(fullLines, fullTop + ((fullBottom - fullTop) * 0.45f))
            } else null

        if (bestName.isNullOrBlank() && localId.isNullOrBlank()) return null

        return ScannedCardInfo(
            name = inferExName(bestName, guideLines.joinToString("\n") { it.text }),
            localId = localId,
            setTotal = setTotal,
            setCode = setCode
        )
    }

    internal fun extractHeaderName(visionText: Text): String? {
        val lines = visionText.textBlocks.flatMap { it.lines }
        if (lines.isEmpty()) return null
        val best = lines
            .mapNotNull { line ->
                val cleaned = cleanCandidateLine(line.text)
                if (cleaned != null) {
                    val height = line.boundingBox?.height() ?: 0
                    cleaned to height
                } else {
                    null
                }
            }
            .maxByOrNull { (_, height) -> height }
            ?.first
        return inferExName(best, visionText.text)
    }

    private fun findBestName(lines: List<Text.Line>, upperCutOff: Float): String? {
        val candidates = lines
            .filter { line ->
                val box = line.boundingBox ?: return@filter true
                box.centerY() <= upperCutOff
            }

        return candidates
            .mapNotNull { line ->
                val cleaned = cleanCandidateLine(line.text)
                if (cleaned != null) {
                    val height = line.boundingBox?.height() ?: 0
                    cleaned to height
                } else {
                    null
                }
            }
            .maxByOrNull { (_, height) -> height }
            ?.first
    }

    /** Treat a clearly read ex rule as a search hint, not confirmation of a variant. */
    internal fun inferExName(name: String?, text: String): String? {
        val normalizedName = name?.lowercase(Locale.ROOT)
        if (normalizedName.isNullOrBlank()) return normalizedName
        val normalizedText = text.lowercase(Locale.ROOT)
        val exRule = Regex(
            """(?:pok[eé]mon\s*ex\s*(?:rule|regla)|regla\s+(?:de\s+)?(?:los?\s+)?pok[eé]mon\s*ex)\b""",
            RegexOption.IGNORE_CASE
        )
        if (!exRule.containsMatchIn(normalizedText)) return normalizedName
        if (Regex("""\s+ex$""").containsMatchIn(normalizedName)) return normalizedName
        if (normalizedName.endsWith("ex") && normalizedName.length > 2) {
            return normalizedName.dropLast(2).trimEnd() + " ex"
        }
        return "$normalizedName ex"
    }

    internal fun extractSetCode(text: String): String? {
        val upper = text.uppercase(Locale.ROOT)
        for (match in SET_CODE_WITH_LANG_REGEX.findAll(upper)) {
            val candidate = match.groupValues[1]
            if (candidate in KNOWN_SET_CODES) return candidate
        }
        for (token in Regex("""\b[A-Z]{3}\b""").findAll(upper)) {
            if (token.value in KNOWN_SET_CODES) return token.value
        }
        return null
    }

    internal fun extractCodePair(text: String, allowSpaceSeparatedPair: Boolean = false): Pair<String, String>? {
        val scored = mutableListOf<Pair<Pair<String, String>, Int>>()
        val lower = text.lowercase(Locale.ROOT)

        for (match in CARD_NUMBER_REGEX.findAll(lower)) {
            val rawLeft = normalizeCodeToken(match.groupValues[1]) ?: continue
            val rawRight = normalizeCodeToken(match.groupValues[2]) ?: continue
            scored.add((rawLeft to rawRight) to scoreCodeCandidate(rawLeft, rawRight, explicitSeparator = true))
        }

        if (scored.isEmpty()) {
            val upper = text.uppercase(Locale.ROOT)
            for (match in SET_LANG_SPACE_CODE_REGEX.findAll(upper)) {
                val rawLeft = normalizeCodeToken(match.groupValues[2].lowercase(Locale.ROOT)) ?: continue
                val rawRight = normalizeCodeToken(match.groupValues[3].lowercase(Locale.ROOT)) ?: continue
                val totalNum = rawRight.toIntOrNull() ?: 0
                if (totalNum >= 20) {
                    scored.add((rawLeft to rawRight) to scoreCodeCandidate(rawLeft, rawRight, explicitSeparator = false))
                }
            }
        }

        if (scored.isEmpty() && allowSpaceSeparatedPair) {
            for (match in MASK_SPACE_CODE_REGEX.findAll(lower)) {
                val rawLeft = normalizeCodeToken(match.groupValues[1]) ?: continue
                val rawRight = normalizeCodeToken(match.groupValues[2]) ?: continue
                val leftNum = rawLeft.toIntOrNull() ?: 0
                val totalNum = rawRight.toIntOrNull() ?: 0
                if (totalNum in 20..400 && leftNum in 1..(totalNum + 150)) {
                    scored.add((rawLeft to rawRight) to scoreCodeCandidate(rawLeft, rawRight, explicitSeparator = false))
                }
            }
        }

        if (scored.isEmpty()) {
            for (match in MERGED_SLASH_CODE_REGEX.findAll(lower)) {
                val rawLeft = normalizeCodeToken(match.groupValues[1]) ?: continue
                val rawRight = normalizeCodeToken(match.groupValues[2]) ?: continue
                val totalNum = rawRight.toIntOrNull() ?: 0
                if (totalNum >= 20) {
                    scored.add((rawLeft to rawRight) to scoreCodeCandidate(rawLeft, rawRight, explicitSeparator = false))
                }
            }
        }

        return scored.maxByOrNull { it.second }?.first
    }

    private fun scoreCodeCandidate(left: String, right: String, explicitSeparator: Boolean): Int {
        var score = if (explicitSeparator) 100 else 40
        val leftNum = left.filter { it.isDigit() }.toIntOrNull() ?: return 0
        val rightNum = right.filter { it.isDigit() }.toIntOrNull() ?: return 0

        if (rightNum >= 20) score += 25
        if (rightNum in 10..400) score += 10
        if (leftNum in 1..(rightNum + 150)) score += 15
        if (left.length == 3 && right.length == 3) score += 10
        if (left.startsWith("gg") || left.startsWith("tg")) score += 15
        if (rightNum < 5) score -= 40
        return score
    }

    private fun normalizeCodeToken(token: String): String? {
        if (!token.any { it.isDigit() }) return null
        val digitStart = token.indexOfFirst { it.isDigit() || it == 'o' || it == 'i' || it == 'l' }
        if (digitStart == -1) return null

        val prefix = token.substring(0, digitStart)
        if (prefix.isNotEmpty() && prefix !in ATTACHED_LANG_PREFIXES && prefix !in ALLOWED_ALPHANUM_PREFIXES) {
            return null
        }

        val numericPart = token.substring(digitStart)
            .replace('o', '0')
            .replace('i', '1')
            .replace('l', '1')
            .replace('s', '5')
            .replace('b', '8')
            .replace('z', '2')

        if (!numericPart.all { it.isDigit() }) return null
        val cleanPrefix = if (prefix in ATTACHED_LANG_PREFIXES) "" else prefix
        return "$cleanPrefix$numericPart"
    }

    internal fun cleanCandidateLine(rawText: String): String? {
        val text = rawText.lowercase(Locale.ROOT)
            .replace(HP_REGEX, " ")
            .replace(EX_WITH_HP_REGEX, " ex ")
            .replace(LEVEL_REGEX, " ")
            .replace(LEADING_STAGE_REGEX, "")
            .replace(TRAILING_HP_DIGITS_REGEX, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('-', '|', ':', '.', ',')
            .replace(DUPLICATE_EX_REGEX, " ex")

        if (text.length < 2) return null

        val upper = text.uppercase(Locale.ROOT)
        if (upper in NON_NAME_PREFIXES) return null
        if (upper.startsWith("EVOLVES FROM") || upper.startsWith("EVOLUCIONA DE")) return null
        if (Regex("""\b(?:nintendo|game\s*freak|creatures|copyright|illustrator|illus)\b""").containsMatchIn(text)) return null
        if (rawText.contains('©') || rawText.contains('™') || rawText.contains('®')) return null
        if (CARD_NUMBER_REGEX.containsMatchIn(text)) return null
        if (!text.any { it.isLetter() }) return null
        if (text.count { it.isLetter() } < 2) return null

        if (text.split(' ').size > 5) return null

        return text
    }
}
