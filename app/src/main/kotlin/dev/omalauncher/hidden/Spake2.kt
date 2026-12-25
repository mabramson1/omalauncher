package dev.omalauncher.hidden

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

internal class Spake2(
    private val client: Boolean,
    password: ByteArray,
    random: SecureRandom = SecureRandom(),
) {
    private val passwordHash = sha512(password)
    private val passwordScalar = inPrimeOrder(little(passwordHash).mod(ORDER))
    private val secret = little(ByteArray(64).also(random::nextBytes)).mod(ORDER).shiftLeft(3)

    val message: ByteArray = (BASE * secret + (if (client) M else N) * passwordScalar).encoded()

    fun key(theirs: ByteArray): ByteArray {
        val shared = (Point.decoded(theirs) + (if (client) N else M).negated() * passwordScalar) * secret
        val transcript = ByteArrayOutputStream()
        val messages = if (client) listOf(message, theirs) else listOf(theirs, message)
        for (part in listOf(CLIENT_NAME, SERVER_NAME) + messages + listOf(shared.encoded(), passwordHash)) {
            transcript.write(ByteArray(8) { i -> (part.size.toLong() shr (8 * i)).toByte() })
            transcript.write(part)
        }
        return sha512(transcript.toByteArray())
    }

    private class Point(
        val x: BigInteger,
        val y: BigInteger,
        val z: BigInteger,
        val t: BigInteger,
    ) {
        operator fun plus(o: Point): Point {
            val a = (y - x) * (o.y - o.x) % P
            val b = (y + x) * (o.y + o.x) % P
            val c = TWO * D * t % P * o.t % P
            val d = TWO * z * o.z % P
            val e = b - a
            val f = d - c
            val g = d + c
            val h = b + a
            return Point((e * f).mod(P), (g * h).mod(P), (f * g).mod(P), (e * h).mod(P))
        }

        operator fun times(n: BigInteger): Point {
            var sum = ZERO
            for (bit in n.bitLength() - 1 downTo 0) {
                sum += sum
                if (n.testBit(bit)) sum += this
            }
            return sum
        }

        fun negated() = Point((P - x).mod(P), y, z, (P - t).mod(P))

        fun encoded(): ByteArray {
            val over = z.modInverse(P)
            val out = bytes((y * over).mod(P))
            if ((x * over).mod(P).testBit(0)) out[31] = (out[31].toInt() or 0x80).toByte()
            return out
        }

        companion object {
            val ZERO = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

            fun decoded(encoded: ByteArray): Point {
                require(encoded.size == 32) { "a point is 32 bytes, not ${encoded.size}" }
                val y = little(encoded.copyOf().also { it[31] = (it[31].toInt() and 0x7f).toByte() })
                val yy = y * y % P
                val xx = (yy - BigInteger.ONE).mod(P) * (D * yy + BigInteger.ONE).modInverse(P) % P
                var x = xx.modPow((P + 3.toBigInteger()).shiftRight(3), P)
                if (x * x % P != xx) x = x * ROOT % P
                require(x * x % P == xx) { "not a point on the curve" }
                if (x.testBit(0) != (encoded[31].toInt() and 0x80 != 0)) x = (P - x).mod(P)
                return Point(x, y, BigInteger.ONE, x * y % P)
            }
        }
    }

    private companion object {
        val CLIENT_NAME = "adb pair client\u0000".toByteArray()
        val SERVER_NAME = "adb pair server\u0000".toByteArray()

        val TWO: BigInteger = BigInteger.valueOf(2)
        val P: BigInteger = BigInteger.ONE.shiftLeft(255) - 19.toBigInteger()
        val D: BigInteger = ((-121665).toBigInteger() * 121666.toBigInteger().modInverse(P)).mod(P)
        val ROOT: BigInteger = TWO.modPow((P - BigInteger.ONE).shiftRight(2), P)
        val ORDER: BigInteger = BigInteger.ONE.shiftLeft(252) + BigInteger("27742317777372353535851937790883648493")

        val BASE = Point.decoded(hex("5866666666666666666666666666666666666666666666666666666666666666"))
        val M = Point.decoded(hex("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e"))
        val N = Point.decoded(hex("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778"))

        fun inPrimeOrder(scalar: BigInteger): BigInteger = (0..2).fold(scalar) { s, bit -> if (s.testBit(bit)) s + ORDER.shiftLeft(bit) else s }

        fun little(bytes: ByteArray) = BigInteger(1, bytes.reversedArray())

        fun bytes(n: BigInteger): ByteArray {
            val big = n.toByteArray()
            return ByteArray(32) { i -> big.getOrElse(big.lastIndex - i) { 0 } }
        }

        fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        fun sha512(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-512").digest(bytes)
    }
}
