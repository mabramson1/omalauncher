package dev.omalauncher.voice

import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class TaskHistory(
    private val file: File,
) {
    enum class Outcome { Done, Stopped, Failed }

    data class Run(
        val asked: String,
        val agent: String,
        val at: Long,
        val ms: Long,
        val steps: Int,
        val outcome: Outcome,
        val trail: List<List<String>>,
    )

    val runs = mutableStateListOf<Run>().apply { addAll(read()) }

    fun add(run: Run) {
        runs.add(0, run)
        while (runs.size > MAX) runs.removeAt(runs.lastIndex)
        write()
    }

    fun times(asked: String): Int = runs.count { it.outcome == Outcome.Done && alike(it.asked, asked) }

    fun clear() {
        runs.clear()
        write()
    }

    private fun write() {
        val array = JSONArray()
        for (r in runs) {
            array.put(
                JSONObject()
                    .put("asked", r.asked)
                    .put("agent", r.agent)
                    .put("at", r.at)
                    .put("ms", r.ms)
                    .put("steps", r.steps)
                    .put("outcome", r.outcome.name)
                    .put("trail", JSONArray(r.trail.map { JSONArray(it) })),
            )
        }
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, ".${file.name}.tmp")
            tmp.writeText(array.toString())
            tmp.renameTo(file)
        }
    }

    private fun read(): List<Run> =
        runCatching {
            val array = JSONArray(file.readText())
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val trail = o.optJSONArray("trail")?.let { t -> (0 until t.length()).mapNotNull { j -> t.optJSONArray(j)?.let { s -> (0 until s.length()).map(s::optString) } } }.orEmpty()
                Run(
                    o.optString("asked"),
                    o.optString("agent"),
                    o.optLong("at"),
                    o.optLong("ms"),
                    o.optInt("steps"),
                    Outcome.entries.firstOrNull { it.name == o.optString("outcome") } ?: Outcome.Done,
                    trail,
                )
            }
        }.getOrNull().orEmpty()

    companion object {
        private const val MAX = 40
        private const val ALIKE = 0.8

        fun alike(
            a: String,
            b: String,
        ): Boolean {
            val one = Quick.plain(a).split(' ').toSet()
            val two = Quick.plain(b).split(' ').toSet()
            val all = (one + two).size
            if (one.filter(::counts) != two.filter(::counts)) return false
            return all > 0 && (one intersect two).size >= all * ALIKE
        }

        private fun counts(word: String) = word.any(Char::isDigit)
    }
}
