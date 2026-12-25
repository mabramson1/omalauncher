package dev.omalauncher.hidden

import android.net.ssl.SSLSockets
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket

internal class AdbPairing(
    private val key: AdbKey,
) {
    class WrongCode : IOException("the code doesn't match")

    @RequiresApi(Build.VERSION_CODES.S)
    @WorkerThread
    fun pair(
        at: InetSocketAddress,
        code: String,
    ) {
        val socket = key.tls().socketFactory.createSocket() as SSLSocket
        socket.use {
            it.connect(at, WAIT_MS)
            it.soTimeout = WAIT_MS
            it.tcpNoDelay = true
            it.startHandshake()
            val exported = SSLSockets.exportKeyingMaterial(it, "adb-label\u0000", null, EXPORTED) ?: throw IOException("the connection gave no key")
            val talk = Spake2(client = true, code.toByteArray() + exported)
            val input = DataInputStream(it.inputStream)
            val output = DataOutputStream(it.outputStream)
            send(output, SPAKE, talk.message)
            val sealed = Sealed(talk.key(receive(input, SPAKE)))
            val me = ByteArray(PEER).also { peer -> key.publicKey(NAME).copyInto(peer, 1) }
            send(output, PEER_INFO, sealed.shut(me))
            val theirs =
                try {
                    receive(input, PEER_INFO)
                } catch (e: IOException) {
                    throw WrongCode().initCause(e)
                }
            try {
                sealed.open(theirs)
            } catch (e: AEADBadTagException) {
                throw WrongCode().initCause(e)
            }
        }
    }

    private fun send(
        output: DataOutputStream,
        type: Int,
        payload: ByteArray,
    ) {
        output.writeByte(VERSION)
        output.writeByte(type)
        output.writeInt(payload.size)
        output.write(payload)
        output.flush()
    }

    private fun receive(
        input: DataInputStream,
        type: Int,
    ): ByteArray {
        input.readByte()
        val got = input.readByte().toInt()
        val size = input.readInt()
        if (got != type || size !in 1..2 * PEER) throw IOException("unexpected pairing message: type $got, $size bytes")
        return ByteArray(size).also(input::readFully)
    }

    internal class Sealed(
        material: ByteArray,
    ) {
        private val aes = SecretKeySpec(hkdf(material, INFO).copyOf(16), "AES")
        private var shuts = 0L
        private var opens = 0L

        fun shut(plain: ByteArray): ByteArray = cipher(Cipher.ENCRYPT_MODE, shuts++).doFinal(plain)

        fun open(shut: ByteArray): ByteArray = cipher(Cipher.DECRYPT_MODE, opens++).doFinal(shut)

        private fun cipher(
            mode: Int,
            count: Long,
        ): Cipher {
            val nonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putLong(count).array()
            return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, aes, GCMParameterSpec(128, nonce)) }
        }

        private fun hkdf(
            material: ByteArray,
            info: ByteArray,
        ): ByteArray {
            val extracted = hmac(ByteArray(32), material)
            return hmac(extracted, info + byteArrayOf(1))
        }

        private fun hmac(
            key: ByteArray,
            data: ByteArray,
        ): ByteArray = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)
    }

    companion object {
        const val NAME = "omalauncher@phone"

        private val INFO = "adb pairing_auth aes-128-gcm key".toByteArray()
        private const val WAIT_MS = 10_000
        private const val EXPORTED = 64
        private const val PEER = 8192
        private const val VERSION = 1
        private const val SPAKE = 0
        private const val PEER_INFO = 1
    }
}
