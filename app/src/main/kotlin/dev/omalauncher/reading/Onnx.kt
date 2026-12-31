package dev.omalauncher.reading

import android.util.Log

internal object OnnxNative {
    external fun start(path: String): Boolean

    external fun open(
        model: ByteArray,
        threads: Int,
    ): Long

    external fun run(
        session: Long,
        input: FloatArray,
        count: Int,
        height: Int,
        width: Int,
        shape: IntArray,
    ): FloatArray?

    external fun close(session: Long)
}

internal class Onnx private constructor(
    private var session: Long,
) {
    class Said(
        val data: FloatArray,
        val shape: IntArray,
    )

    fun run(
        input: FloatArray,
        count: Int,
        height: Int,
        width: Int,
    ): Said? {
        val shape = IntArray(MOST_DIMENSIONS)
        return OnnxNative.run(session, input, count, height, width, shape)?.let { Said(it, shape) }
    }

    fun close() {
        OnnxNative.close(session)
        session = 0
    }

    companion object {
        private const val MOST_DIMENSIONS = 8

        fun open(
            model: ByteArray,
            threads: Int,
        ): Onnx? = OnnxNative.open(model, threads).takeIf { it != 0L }?.let(::Onnx)

        fun start(): Boolean =
            try {
                System.loadLibrary("onnx")
                OnnxNative.start("libonnxruntime.so")
            } catch (e: UnsatisfiedLinkError) {
                Log.w("reading", "no words are read off pictures without the onnx library", e)
                false
            }
    }
}
