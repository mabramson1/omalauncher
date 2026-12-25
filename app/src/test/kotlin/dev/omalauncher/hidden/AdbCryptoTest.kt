package dev.omalauncher.hidden

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AdbCryptoTest {
    private val phone = "950848".toByteArray()

    @Test
    fun bothSidesOfTheSameCodeGetTheSameKey() {
        val app = Spake2(client = true, phone)
        val system = Spake2(client = false, phone)
        assertArrayEquals(app.key(system.message), system.key(app.message))
    }

    @Test
    fun anotherCodeGetsAnotherKey() {
        val app = Spake2(client = true, "111111".toByteArray())
        val system = Spake2(client = false, phone)
        assertFalse(app.key(system.message).contentEquals(system.key(app.message)))
    }

    @Test
    fun theCertificateIsSignedByItsOwnKey() {
        val certificate = AdbKey.made().certificate
        certificate.verify(certificate.publicKey)
        assertEquals("CN=Omalauncher", certificate.subjectX500Principal.name)
    }
}
