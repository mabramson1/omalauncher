package dev.omalauncher.voice

import org.json.JSONObject

internal object FastModels {
    private val FAMILIES =
        listOf("helium", "grok.*\\bfast", "composer", "haiku", "luna", "terra", "flash.?lite", "flash", "hydrogen", "(?:fast|lite|mini|turbo)")
            .map { Regex("\\b$it\\b", RegexOption.IGNORE_CASE) }
    private val EFFORTS = listOf("medium", null, "high", "xhigh|extra high|max", "low", "minimal")
    private val THINKING = EFFORTS.map { words -> words?.let { Regex("\\b(?:$it)\\b", RegexOption.IGNORE_CASE) } }
    private val VERSION = Regex("\\d+(?:\\.\\d+)?")

    fun best(
        offered: List<JSONObject>,
        id: String,
        name: String,
    ): JSONObject? {
        val words = offered.associateWith { it.optString(id) + " " + it.optString(name) }
        val family = FAMILIES.firstOrNull { f -> words.values.any(f::containsMatchIn) } ?: return null
        return words.filterValues(family::containsMatchIn).minWithOrNull(compareBy({ thinking(it.value) }, { -version(it.key.optString(id)) }))?.key
    }

    private fun thinking(words: String): Int = THINKING.indexOfFirst { it?.containsMatchIn(words) == true }.takeIf { it >= 0 } ?: EFFORTS.indexOf(null)

    private fun version(id: String): Double = VERSION.find(id)?.value?.toDoubleOrNull() ?: 0.0
}
