package dev.omalauncher.hidden

import androidx.annotation.WorkerThread
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

internal class AdbLink private constructor(
    private val socket: Socket,
    private val largest: Int,
) : Closeable {
    private class Message(
        val command: Int,
        val first: Int,
        val second: Int,
        val data: ByteArray,
    )

    inner class Stream internal constructor(
        private val id: Int,
    ) : Closeable {
        private val arrived = LinkedBlockingQueue<ByteArray>()
        private val clear = Semaphore(0)

        @Volatile private var theirs = 0

        @Volatile var closed = false
            private set

        val input: InputStream =
            object : InputStream() {
                private var part = ByteArray(0)
                private var at = 0

                private fun more(): Boolean {
                    while (at == part.size) {
                        if (closed && arrived.isEmpty()) return false
                        part = arrived.poll(POLL_MS, TimeUnit.MILLISECONDS) ?: continue
                        at = 0
                    }
                    return true
                }

                override fun read(): Int = if (more()) part[at++].toInt() and 0xff else -1

                override fun read(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ): Int {
                    if (len == 0) return 0
                    if (!more()) return -1
                    val n = minOf(len, part.size - at)
                    part.copyInto(b, off, at, at + n)
                    at += n
                    return n
                }
            }

        internal fun okay(from: Int) {
            theirs = from
            clear.release()
        }

        internal fun got(data: ByteArray) {
            arrived += data
            send(Message(OKAY, id, theirs, ByteArray(0)))
        }

        internal fun ended() {
            closed = true
            clear.release()
        }

        internal fun opened() {
            if (!clear.tryAcquire(WAIT_MS, TimeUnit.MILLISECONDS)) throw IOException("the phone didn't answer")
            if (closed && arrived.isEmpty()) throw IOException("the phone refused the command")
        }

        @WorkerThread
        fun write(bytes: ByteArray) {
            for (at in bytes.indices step largest) {
                if (closed) throw IOException("the command ended")
                send(Message(WRTE, id, theirs, bytes.copyOfRange(at, minOf(at + largest, bytes.size))))
                if (!clear.tryAcquire(WAIT_MS, TimeUnit.MILLISECONDS)) throw IOException("the command doesn't read")
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            streams -= id
            runCatching { send(Message(CLSE, id, theirs, ByteArray(0))) }
        }
    }

    private val streams = ConcurrentHashMap<Int, Stream>()
    private val ids = AtomicInteger(1)

    init {
        thread(name = "adb-link", isDaemon = true) {
            try {
                val input = DataInputStream(socket.inputStream)
                while (true) {
                    val m = receive(input)
                    val stream = streams[m.second] ?: continue
                    when (m.command) {
                        OKAY -> stream.okay(m.first)
                        WRTE -> stream.got(m.data)
                        CLSE -> {
                            streams -= m.second
                            stream.ended()
                        }
                    }
                }
            } catch (_: IOException) {
            } finally {
                streams.values.forEach { it.ended() }
                streams.clear()
            }
        }
    }

    private fun send(m: Message) = synchronized(this) { send(socket, m) }

    @WorkerThread
    fun open(service: String): Stream {
        val id = ids.getAndIncrement()
        val stream = Stream(id)
        streams[id] = stream
        send(Message(OPEN, id, 0, "$service\u0000".toByteArray()))
        stream.opened()
        return stream
    }

    @WorkerThread
    fun run(command: String): String = open("exec:$command").use { it.input.readBytes().decodeToString() }

    @WorkerThread
    fun leave(
        command: String,
        hello: String,
    ) {
        val said = StringBuilder()
        for (line in open("exec:$command").input.bufferedReader().lineSequence()) {
            if (hello in line) return
            said.appendLine(line)
        }
        throw IOException("the helper didn't start: ${said.takeLast(400)}")
    }

    override fun close() {
        runCatching { socket.close() }
    }

    companion object {
        private const val CNXN = 0x4e584e43
        private const val STLS = 0x534c5453
        private const val OPEN = 0x4e45504f
        private const val OKAY = 0x59414b4f
        private const val WRTE = 0x45545257
        private const val CLSE = 0x45534c43
        private const val AUTH = 0x48545541

        private const val VERSION = 0x01000001
        private const val STLS_VERSION = 0x01000000
        private const val LARGEST = 1 shl 20
        private const val WAIT_MS = 10_000L
        private const val POLL_MS = 200L

        @WorkerThread
        fun to(
            at: InetSocketAddress,
            key: AdbKey,
        ): AdbLink {
            val plain = Socket()
            try {
                plain.connect(at, WAIT_MS.toInt())
                plain.soTimeout = WAIT_MS.toInt()
                plain.tcpNoDelay = true
                send(plain, Message(CNXN, VERSION, LARGEST, "host::features=cmd,shell_v2".toByteArray()))
                val asked = receive(DataInputStream(plain.inputStream))
                if (asked.command == AUTH) throw IOException("the phone asked for a key without wireless debugging's encryption")
                if (asked.command != STLS) throw IOException("the phone answered something else")
                send(plain, Message(STLS, STLS_VERSION, 0, ByteArray(0)))
                val safe = key.tls().socketFactory.createSocket(plain, at.address.hostAddress, at.port, true) as SSLSocket
                safe.useClientMode = true
                safe.startHandshake()
                val hello = receive(DataInputStream(safe.inputStream))
                if (hello.command != CNXN) throw IOException("the phone didn't let us in")
                safe.soTimeout = 0
                return AdbLink(safe, hello.second.coerceIn(4096, LARGEST))
            } catch (e: IOException) {
                runCatching { plain.close() }
                throw e
            }
        }

        private fun send(
            to: Socket,
            m: Message,
        ) {
            val out = ByteBuffer.allocate(24 + m.data.size).order(ByteOrder.LITTLE_ENDIAN)
            out.putInt(m.command).putInt(m.first).putInt(m.second).putInt(m.data.size)
            out.putInt(m.data.sumOf { it.toInt() and 0xff }).putInt(m.command.inv()).put(m.data)
            to.outputStream.write(out.array())
            to.outputStream.flush()
        }

        private fun receive(input: DataInputStream): Message {
            val head = ByteBuffer.wrap(ByteArray(24).also(input::readFully)).order(ByteOrder.LITTLE_ENDIAN)
            val command = head.getInt(0)
            val size = head.getInt(12)
            if (head.getInt(20) != command.inv() || size !in 0..LARGEST) throw IOException("the phone sent something unreadable")
            return Message(command, head.getInt(4), head.getInt(8), ByteArray(size).also(input::readFully))
        }
    }
}
