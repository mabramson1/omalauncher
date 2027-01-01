package dev.omalauncher.speed

import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager
import android.os.Process
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import java.io.File

internal enum class HeavyWork { Reading, Hearing, Speaking }

internal object Tuned {
    const val USUAL_THREADS = 4
    private const val BOOST = "boost"

    private fun prefs(context: Context) = context.getSharedPreferences("speed", Context.MODE_PRIVATE)

    fun threads(
        context: Context,
        work: HeavyWork,
    ): Int = prefs(context).getInt(work.name, USUAL_THREADS).coerceIn(1, Runtime.getRuntime().availableProcessors())

    fun keepThreads(
        context: Context,
        work: HeavyWork,
        count: Int,
    ) = prefs(context).edit { putInt(work.name, count) }

    fun boosts(context: Context): Boolean = prefs(context).getBoolean(BOOST, false)

    fun keepBoost(
        context: Context,
        on: Boolean,
    ) = prefs(context).edit { putBoolean(BOOST, on) }

    fun counts(): List<Int> = listOf(2, 4, 6, 8).filter { it <= Runtime.getRuntime().availableProcessors() }.ifEmpty { listOf(1) }
}

internal interface Boost : AutoCloseable {
    fun <T> run(work: () -> T): T

    companion object {
        fun threads(): Set<Int> = File("/proc/self/task").list().orEmpty().mapNotNullTo(HashSet(), String::toIntOrNull)

        fun of(
            context: Context,
            threads: Set<Int>,
        ): Boost? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) HintBoost.of(context, threads + Process.myTid()) else null
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private class HintBoost(
    private val session: PerformanceHintManager.Session,
) : Boost {
    override fun <T> run(work: () -> T): T {
        val from = System.nanoTime()
        try {
            return work()
        } finally {
            session.reportActualWorkDuration((System.nanoTime() - from).coerceAtLeast(1))
        }
    }

    override fun close() = session.close()

    companion object {
        private const val TARGET_NS = 8_000_000L

        fun of(
            context: Context,
            threads: Set<Int>,
        ): Boost? =
            runCatching { context.getSystemService(PerformanceHintManager::class.java)?.createHintSession(threads.toIntArray(), TARGET_NS)?.let(::HintBoost) }.getOrNull()
    }
}
