package com.expensetracker.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import javax.crypto.KeyGenerator

class AesGcmCryptoTest {
    private fun generateTestKey() = KeyGenerator.getInstance("AES").apply {
        init(256)
    }.generateKey()

    @Test
    fun roundTripsPlaintextWithRandomIvAndRejectsTampering() {
        val key = generateTestKey()
        val secret = "sk-expense-tracker-secret-123456"

        val enc1 = AesGcmCrypto.encrypt(key, secret)
        val enc2 = AesGcmCrypto.encrypt(key, secret)

        assertNotEquals(enc1, enc2)
        assertFalse(enc1.contains(secret))
        assertEquals(secret, AesGcmCrypto.decrypt(key, enc1))
        assertEquals(secret, AesGcmCrypto.decrypt(key, enc2))

        val tampered = enc1.dropLast(2) + if (enc1.endsWith("AA")) "BB" else "AA"
        assertNull(AesGcmCrypto.decrypt(key, tampered))
        assertNull(AesGcmCrypto.decrypt(generateTestKey(), enc1))
        assertNull(AesGcmCrypto.decrypt(key, "not-valid-base64!!!"))
    }
}
