package dev.omalauncher.llm

import org.json.JSONArray
import org.json.JSONObject

object LocalScrub {
    const val MARK = "[PHI]"
    const val MAX_TOKENS = 384
    private const val LONGEST = 80

    private val SYSTEM =
        """
        You find details that identify a patient or another private person in a text. Reply with only a JSON array of strings: each one copied exactly as it is written in the text. Include people's names, dates tied to a person (birth, admission, visit, death), ages over 89, street addresses, cities and places smaller than a state, phone and fax numbers, emails, record, account, insurance, licence and device numbers, and web or IP addresses tied to a person.
        Leave out placeholders in square brackets such as [NAME] or [DATE], drug names, diagnoses, lab values, doses, hospital departments and job titles. Reply [] when there are none.
        """.trimIndent()

    fun messages(text: String): JSONArray =
        JSONArray()
            .put(JSONObject().put("role", "system").put("content", SYSTEM))
            .put(JSONObject().put("role", "user").put("content", text))

    fun parse(reply: String): List<String>? {
        val start = reply.indexOf('[')
        val end = reply.lastIndexOf(']')
        if (start < 0 || end < start) return null
        val array = runCatching { JSONArray(reply.substring(start, end + 1)) }.getOrNull() ?: return null
        return (0 until array.length()).mapNotNull { array.opt(it) as? String }
    }

    fun apply(
        text: String,
        found: List<String>,
    ): Pair<String, Int> {
        val wanted =
            found
                .map { it.trim() }
                .filter { it.length in 2..LONGEST && it in text && !PLACEHOLDER.matches(it) && identifying(it) }
                .distinct()
                .sortedByDescending { it.length }
        var out = text
        var removed = 0
        for (item in wanted) {
            val pattern = Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(item) + "(?![\\p{L}\\p{N}])")
            out =
                pattern.replace(out) {
                    removed++
                    MARK
                }
        }
        return out to removed
    }

    fun identifying(item: String): Boolean {
        val digits = item.count(Char::isDigit)
        if ('@' in item) return true
        if (digits > 0) return digits >= 5 && !DECIMAL.containsMatchIn(item)
        val words = item.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
        return words.isNotEmpty() && words.first().let(::named) && words.all { it.lowercase() in PARTICLES || named(it) }
    }

    private fun named(word: String) = word[0].isUpperCase() && word.any(Char::isLowerCase) && word.none(Char::isDigit)

    private val PARTICLES = setOf("de", "del", "la", "le", "da", "di", "du", "van", "von", "der", "den", "bin", "ibn", "al", "el", "y")
    private val DECIMAL = Regex("""\d[.,]\d""")
    private val PLACEHOLDER = Regex("""\[[A-Z0-9+ ]+]""")
}
