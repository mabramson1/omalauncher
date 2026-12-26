package dev.omalauncher.hidden

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class HiddenHelper private constructor(
    private val socket: Socket,
) : Closeable {
    private val input = DataInputStream(socket.inputStream.buffered())
    private val output = DataOutputStream(socket.outputStream.buffered())

    @Volatile var alive = true
        private set

    @WorkerThread
    @Synchronized
    private fun ask(
        command: String,
        words: List<String> = emptyList(),
    ): ByteArray? {
        if (!alive) throw IOException("the hidden screen is gone")
        try {
            output.writeUTF(command)
            output.writeInt(words.size)
            words.forEach(output::writeUTF)
            output.flush()
            val type = input.readUnsignedByte()
            val size = input.readInt()
            if (size !in 0..LARGEST) throw IOException("the hidden screen sent $size bytes")
            val payload = ByteArray(size).also(input::readFully)
            return when (type) {
                ShellScreen.OKAY -> payload
                ShellScreen.NOTHING -> null
                else -> throw Refused(payload.decodeToString())
            }
        } catch (e: Refused) {
            throw e
        } catch (e: IOException) {
            close()
            throw e
        }
    }

    class Refused(
        why: String,
    ) : IOException(why)

    @WorkerThread
    fun screen(
        width: Int,
        height: Int,
        dpi: Int,
    ): Pair<Int, String> {
        val said = ask(ShellScreen.SCREEN, listOf(width, height, dpi).map(Int::toString))?.decodeToString() ?: throw IOException("no hidden screen")
        return said.substringBefore(' ').toInt() to said.substringAfter(' ')
    }

    @WorkerThread
    fun shot(
        edge: Int,
        quality: Int = QUALITY,
    ): Bitmap? = ask(ShellScreen.SHOT, listOf("$edge", "$quality"))?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }

    @WorkerThread
    fun key(
        code: Int,
        meta: Int = 0,
    ): Boolean = ask(ShellScreen.KEY, listOf("$code", "$meta")) != null

    @WorkerThread
    fun write(text: String): Boolean = ask(ShellScreen.TEXT, listOf(text)) != null

    @WorkerThread
    fun touch(fingers: List<List<Float>>): Boolean = ask(ShellScreen.TOUCH, fingers.map { it.joinToString(" ") }) != null

    @WorkerThread
    fun run(vararg words: String): String = ask(ShellScreen.RUN, words.toList())?.decodeToString().orEmpty().trim()

    @WorkerThread
    fun awake(): Boolean = ask(ShellScreen.AWAKE) != null

    @WorkerThread
    fun closeScreen() {
        ask(ShellScreen.CLOSE)
    }

    override fun close() {
        alive = false
        runCatching { socket.close() }
    }

    companion object {
        private const val LARGEST = 32 shl 20
        private const val QUALITY = 85
        private const val WAIT_MS = 10_000
        private const val SECRET = 32

        @WorkerThread
        fun started(
            link: AdbLink,
            apk: String,
        ): HiddenHelper {
            val secret = ByteArray(SECRET).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
            val stream = link.open("exec:trap '' HUP; CLASSPATH=$apk exec app_process / ${ShellScreen::class.java.name}")
            stream.write("$secret\n".toByteArray())
            val said = StringBuilder()
            var port: Int? = null
            for (line in stream.input.bufferedReader().lineSequence()) {
                port = line.substringAfter(ShellScreen.HELLO, "").toIntOrNull()
                if (port != null) break
                said.appendLine(line)
            }
            val at = port ?: throw IOException("the hidden screen didn't start: ${said.takeLast(400)}")
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(ShellScreen.HERE, at), WAIT_MS)
                socket.tcpNoDelay = true
                socket.outputStream.write(secret.toByteArray())
                socket.outputStream.flush()
                return HiddenHelper(socket)
            } catch (e: IOException) {
                runCatching { socket.close() }
                throw e
            }
        }
    }
}
