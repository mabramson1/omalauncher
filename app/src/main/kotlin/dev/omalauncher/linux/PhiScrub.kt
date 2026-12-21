package dev.omalauncher.linux

import dev.omalauncher.Runtime
import dev.omalauncher.theme.Style

object PhiScrub {
    const val RAW = "!raw "

    data class Scrubbed(
        val text: String,
        val removed: Int,
    )

    private const val NAME = """[A-Z][a-zA-Z'’-]+(?:\s+[A-Z][a-zA-Z'’-]+)?"""
    private const val MONTH = """(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)"""

    private val RULES: List<Pair<Regex, (MatchResult) -> String>> =
        listOf(
            Regex("""\b\d{3}-\d{2}-\d{4}\b""") to { _ -> "[SSN]" },
            Regex("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+""") to { _ -> "[EMAIL]" },
            Regex("""(?i)\b(DOB|D\.O\.B\.?|date of birth|born)\b[:\s]*(?:\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}|\d{4}-\d{2}-\d{2}|$MONTH\.?\s+\d{1,2},?\s+\d{4})""") to { m -> "${m.groupValues[1]} [DATE]" },
            Regex("""(?i)\b(MRN|MR#|medical record(?: number)?|acct|account|FIN|CSN|encounter)\b[:#\s]*[A-Z0-9][A-Z0-9-]{3,}""") to { m -> "${m.groupValues[1]} [ID]" },
            Regex("""(?<![\w.])(?:\+?1[\s.-]?)?\(?\d{3}\)?[\s.-]\d{3}[\s.-]\d{4}(?!\d)""") to { _ -> "[PHONE]" },
            Regex("""\b\d{1,2}[/.-]\d{1,2}[/.-](?:19|20)?\d{2}\b(?![/.-]?\d)""") to { _ -> "[DATE]" },
            Regex("""\b(?:19|20)\d{2}-\d{2}-\d{2}\b""") to { _ -> "[DATE]" },
            Regex("""\b$MONTH\.?\s+\d{1,2},?\s+(?:19|20)\d{2}\b""") to { _ -> "[DATE]" },
            Regex("""\b\d{7,}\b""") to { _ -> "[ID]" },
            Regex("""\b\d{1,5}\s+(?:[A-Z][a-z]+\s+){1,3}(?:St|Street|Ave|Avenue|Rd|Road|Blvd|Boulevard|Ln|Lane|Dr|Drive|Pl|Place|Ct|Court|Way|Pkwy|Parkway)\b\.?""") to { _ -> "[ADDRESS]" },
            Regex("""\b(Mr|Mrs|Ms|Miss|Mx)\.?\s+$NAME""") to { m -> "${m.groupValues[1]} [NAME]" },
            Regex("""(?i)\b(pt|patient|name)\b[.:]?\s+(?-i)$NAME""") to { m -> "${m.groupValues[1]} [NAME]" },
            Regex("""(?i)\b(9\d|1[01]\d)\s*(yo|y/o|y\.o\.|-?year-old|years? old)\b""") to { m -> "90+ ${m.groupValues[2]}" },
        )

    private val NOT_NAMES = setOf("In", "On", "At", "With", "Has", "Is", "Was", "Needs", "Called", "Room", "Bed", "Unit", "The", "And", "For", "To", "From", "Of", "A", "An")

    fun scrub(text: String): Scrubbed {
        if (text.startsWith(RAW)) return Scrubbed(text.removePrefix(RAW), 0)
        var out = text
        var removed = 0
        for ((regex, replacement) in RULES) {
            out =
                regex.replace(out) { m ->
                    val nameWord = Regex("""\[NAME]""").containsMatchIn(replacement(m)) && m.value.split(Regex("\\s+")).drop(1).firstOrNull()?.trimEnd('.', ':') in NOT_NAMES
                    if (nameWord) {
                        m.value
                    } else {
                        removed++
                        replacement(m)
                    }
                }
        }
        return Scrubbed(out, removed)
    }
}

internal fun Runtime.agentPrompt(prompt: String): String =
    if (style.style[Style.SCRUB_PHI]) PhiScrub.scrub(prompt).text else prompt.removePrefix(PhiScrub.RAW)

