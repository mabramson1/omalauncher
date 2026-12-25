package dev.omalauncher.hidden

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

internal class AdbKey(
    private val secret: RSAPrivateCrtKey,
) {
    private val public = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(secret.modulus, secret.publicExponent)) as RSAPublicKey

    val certificate: X509Certificate = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(selfSigned())) as X509Certificate

    fun publicKey(name: String): ByteArray {
        val word = BigInteger.ONE.shiftLeft(32)
        val key = ByteBuffer.allocate(12 + 2 * BYTES).order(ByteOrder.LITTLE_ENDIAN)
        key.putInt(BYTES / 4)
        key.putInt((word - public.modulus.modInverse(word)).toInt())
        key.put(little(public.modulus))
        key.put(little(BigInteger.ONE.shiftLeft(2 * BITS).mod(public.modulus)))
        key.putInt(public.publicExponent.toInt())
        return Base64.getEncoder().encode(key.array()) + " $name\u0000".toByteArray()
    }

    fun tls(): SSLContext = SSLContext.getInstance("TLSv1.3").apply { init(arrayOf(Shows()), arrayOf(TrustsAny()), SecureRandom()) }

    private fun little(n: BigInteger): ByteArray {
        val big = n.toByteArray()
        return ByteArray(BYTES) { i -> big.getOrElse(big.lastIndex - i) { 0 } }
    }

    private fun selfSigned(): ByteArray {
        val algorithm = der(0x30, SHA256_WITH_RSA + der(0x05))
        val name = der(0x30, der(0x31, der(0x30, COMMON_NAME + der(0x0c, "Omalauncher".toByteArray()))))
        val valid = der(0x30, der(0x17, "200101000000Z".toByteArray()) + der(0x17, "491231235959Z".toByteArray()))
        val body = der(0x30, der(0x02, byteArrayOf(1)) + algorithm + name + valid + name + public.encoded)
        val signature = Signature.getInstance("SHA256withRSA").apply { initSign(secret); update(body) }.sign()
        return der(0x30, body + algorithm + der(0x03, byteArrayOf(0) + signature))
    }

    private fun der(
        tag: Int,
        content: ByteArray = ByteArray(0),
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        when {
            content.size < 0x80 -> out.write(content.size)
            content.size < 0x100 -> out.write(byteArrayOf(0x81.toByte(), content.size.toByte()))
            else -> out.write(byteArrayOf(0x82.toByte(), (content.size shr 8).toByte(), content.size.toByte()))
        }
        out.write(content)
        return out.toByteArray()
    }

    private inner class Shows : X509ExtendedKeyManager() {
        override fun getClientAliases(keyType: String?, issuers: Array<Principal>?) = arrayOf(ALIAS)

        override fun chooseClientAlias(keyType: Array<String>?, issuers: Array<Principal>?, socket: Socket?) = ALIAS

        override fun chooseEngineClientAlias(keyType: Array<String>?, issuers: Array<Principal>?, engine: SSLEngine?) = ALIAS

        override fun getServerAliases(keyType: String?, issuers: Array<Principal>?): Array<String>? = null

        override fun chooseServerAlias(keyType: String?, issuers: Array<Principal>?, socket: Socket?): String? = null

        override fun getCertificateChain(alias: String?) = arrayOf(certificate)

        override fun getPrivateKey(alias: String?): PrivateKey = secret
    }

    private class TrustsAny : X509ExtendedTrustManager() {
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit

        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?, socket: Socket?) = Unit

        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?, engine: SSLEngine?) = Unit

        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit

        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?, socket: Socket?) = Unit

        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?, engine: SSLEngine?) = Unit

        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }

    companion object {
        private const val ALIAS = "adb"
        private const val BITS = 2048
        private const val BYTES = BITS / 8

        private val SHA256_WITH_RSA = byteArrayOf(0x06, 0x09, 0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x0b)
        private val COMMON_NAME = byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03)

        fun made(): AdbKey = AdbKey(KeyPairGenerator.getInstance("RSA").apply { initialize(BITS) }.generateKeyPair().private as RSAPrivateCrtKey)

        fun kept(file: File): AdbKey {
            runCatching { AdbKey(KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(file.readBytes())) as RSAPrivateCrtKey) }.getOrNull()?.let { return it }
            return made().also { file.writeBytes(it.secret.encoded) }
        }
    }
}
