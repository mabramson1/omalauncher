package dev.omalauncher.skydive

internal class Early {
    private val waiting = ArrayDeque<ByteArray>()
    private var bytes = 0

    fun through(
        pcm: ByteArray,
        open: Boolean,
    ): List<ByteArray> {
        if (open) {
            val all = waiting + pcm
            waiting.clear()
            bytes = 0
            return all
        }
        waiting += pcm
        bytes += pcm.size
        while (bytes > MOST) bytes -= waiting.removeFirst().size
        return emptyList()
    }

    companion object {
        private const val MOST = 16_000 * 2 * 12
        private const val PIECE = 640

        fun pieces(samples: FloatArray): List<ByteArray> =
            samples.asList().chunked(PIECE) { piece ->
                ByteArray(piece.size * 2).also { out ->
                    for ((i, v) in piece.withIndex()) {
                        val n = (v * 32767).toInt().coerceIn(-32768, 32767)
                        out[i * 2] = n.toByte()
                        out[i * 2 + 1] = (n shr 8).toByte()
                    }
                }
            }
    }
}
