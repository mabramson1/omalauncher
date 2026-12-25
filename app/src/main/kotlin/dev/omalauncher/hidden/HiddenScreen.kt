package dev.omalauncher.hidden

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class HiddenScreen private constructor(
    private val stream: AdbLink.Stream,
    private val input: DataInputStream,
    val id: Int,
    val how: String,
) : Closeable {
    @Synchronized
    @WorkerThread
    fun shot(): Bitmap? {
        stream.write("shot\n".toByteArray())
        val (type, payload) = answer(input)
        return if (type == ShellScreen.PICTURE) BitmapFactory.decodeByteArray(payload, 0, payload.size) else null
    }

    override fun close() {
        runCatching { stream.write("quit\n".toByteArray()) }
        stream.close()
    }

    companion object {
        private const val LARGEST = 32 shl 20

        @WorkerThread
        fun made(
            context: Context,
            link: AdbLink,
            width: Int,
            height: Int,
            dpi: Int,
        ): HiddenScreen {
            val stream = link.open("exec:CLASSPATH=${context.applicationInfo.sourceDir} exec app_process / dev.omalauncher.hidden.ShellScreen $width $height $dpi")
            val input = DataInputStream(stream.input)
            val ready = answer(input).second.decodeToString()
            return HiddenScreen(stream, input, ready.substringBefore(' ').toInt(), ready.substringAfter(' '))
        }

        private fun answer(input: DataInputStream): Pair<Int, ByteArray> {
            val before = StringBuilder()
            var matched = 0
            while (matched < ShellScreen.MAGIC.size) {
                val b = input.read()
                if (b < 0) throw IOException("the hidden screen ended: ${before.takeLast(400)}")
                if (b.toByte() == ShellScreen.MAGIC[matched]) {
                    matched++
                } else {
                    matched = if (b.toByte() == ShellScreen.MAGIC[0]) 1 else 0
                    before.append(b.toChar())
                }
            }
            val type = input.readUnsignedByte()
            val size = input.readInt()
            if (size !in 0..LARGEST) throw IOException("the hidden screen sent $size bytes")
            val payload = ByteArray(size).also(input::readFully)
            if (type == ShellScreen.FAILED) throw IOException(payload.decodeToString())
            return type to payload
        }
    }
}
