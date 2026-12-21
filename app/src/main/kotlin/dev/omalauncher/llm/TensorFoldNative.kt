package dev.omalauncher.llm

import androidx.annotation.Keep
import androidx.annotation.WorkerThread

object TensorFoldNative {
    const val VK_UNAVAILABLE = -2
    const val NOT_IN_BUILD = -100

    @Keep
    fun interface Sink {
        @Keep
        fun onText(text: ByteArray)
    }

    val inBuild: Boolean by lazy { runCatching { System.loadLibrary("tensorfold") }.isSuccess && load() }

    @WorkerThread
    @JvmStatic
    external fun generate(
        model: String,
        messages: ByteArray,
        sink: Sink,
    ): Int

    @JvmStatic
    external fun stop()

    @JvmStatic
    private external fun load(): Boolean
}
