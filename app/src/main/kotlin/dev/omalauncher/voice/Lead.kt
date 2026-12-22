package dev.omalauncher.voice

internal class Tail(
    private val most: Int,
) {
    private val chunks = ArrayDeque<FloatArray>()
    private var size = 0

    @Synchronized
    fun add(
        samples: FloatArray,
        n: Int = samples.size,
    ) {
        chunks += samples.copyOf(n)
        size += n
        trim(most)
    }

    @Synchronized
    fun keep(last: Int) = trim(last)

    @Synchronized
    fun take(): FloatArray =
        copy().also {
            chunks.clear()
            size = 0
        }

    @Synchronized
    fun copy(): FloatArray {
        val out = FloatArray(size)
        var at = 0
        for (c in chunks) {
            c.copyInto(out, at)
            at += c.size
        }
        return out
    }

    @Synchronized
    fun last(samples: Int): FloatArray = copy().let { it.copyOfRange(maxOf(0, it.size - samples), it.size) }

    private fun trim(to: Int) {
        while (chunks.isNotEmpty() && size - chunks.first().size >= to) size -= chunks.removeFirst().size
    }
}

internal class Lead(
    private val tail: Tail,
    val called: Boolean = false,
    val names: List<String> = emptyList(),
    val live: Boolean = false,
    private val release: () -> Unit,
) {
    private var taken = false

    @Synchronized
    fun take(): FloatArray {
        if (taken) return FloatArray(0)
        taken = true
        release()
        return tail.take()
    }

    fun drop() {
        take()
    }
}
