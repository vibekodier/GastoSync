package com.expensetracker.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsFilterTest {
    private val realGcashPayment =
        "Your payment of 505 pesos to TikTok repayment has been successfully processed on 11-22-26 09:21:03 AM. Ref no. 012XXXXX."

    @Test
    fun allowsRealGcashPaymentFromKnownSenders() {
        assertTrue(SmsFilter.shouldUploadSms("GCash", realGcashPayment))
        assertTrue(SmsFilter.shouldUploadSms(" gcash ", realGcashPayment))
        assertTrue(SmsFilter.shouldUploadSms("2882", realGcashPayment))
    }

    @Test
    fun rejectsNonGcashSenders() {
        assertFalse(SmsFilter.shouldUploadSms("+639171234567", realGcashPayment))
        assertFalse(SmsFilter.shouldUploadSms("BDO", realGcashPayment))
        assertFalse(SmsFilter.shouldUploadSms(null, realGcashPayment))
    }

    @Test
    fun rejectsSensitiveOrNonExpenseMessages() {
        val blocked = listOf(
            "Your OTP for payment is 123456. Never share it.",
            "Your One-Time PIN for payment is 999999.",
            "Your MPIN was used for a payment.",
            "Your payment PIN is 1234. Do not share this.",
            "Your payment password was changed.",
            "Your payment of PHP 500.00 failed.",
            "Your payment of PHP 300.00 was declined.",
            "Your GCash payment of PHP 320.00 was unsuccessful.",
            "Your payment of PHP 320.00 has been cancelled.",
            "Your payment of PHP 320.00 was canceled.",
            "Please review your payment settings.",
            "GCash App 2.0 payment update available.",
            "Authentication code for your GCash payment: 445566.",
            "Verification code for GCash payment: 112233.",
            "You have received 500 pesos from Juan Dela Cruz.",
            "You've received PHP 500.00 from Maria Santos.",
            "You received PHP 500.00 from Pedro.",
            "We have sent you a PHP 50.00 promo voucher!",
            "Enjoy cashback promos this weekend!",
            "   ",
        )
        for (body in blocked) {
            assertFalse("Expected blocked: $body", SmsFilter.shouldUploadSms("GCash", body))
        }
        assertFalse(SmsFilter.shouldUploadSms("GCash", null))
    }

    @Test
    fun allowsNonTemplatedOutgoingGcashFormats() {
        val allowed = listOf(
            "You have sent PHP 250.00 to 09171234567 (Juan Dela Cruz) on 12-23-26 10:15 AM. Ref. No. 556677889.",
            "You sent P180.00 to Store B via GCash. Ref No. 112233.",
            "You have paid PHP 420.00 to MERALCO using GCash. Ref No. 445566.",
            "Your GCash payment of PHP 320.00 to Starbucks was completed. Ref. No. 778899.",
        )
        for (body in allowed) {
            assertTrue("Expected allowed: $body", SmsFilter.shouldUploadSms("GCash", body))
        }
    }

    @Test
    fun allowsAlternatePaymentWordingWithoutRefNoAndBuildsSha256Key() {
        val altSms = "You paid PHP 120.00 to Jollibee using GCash."
        assertTrue(SmsFilter.shouldUploadSms("GCash", altSms))
        assertNull(SmsFilter.extractRefNo(altSms))

        val key1 = SmsFilter.buildIdempotencyKey(altSms, 1_700_000_000_000L)
        val key1Repeat = SmsFilter.buildIdempotencyKey(altSms, 1_700_000_000_000L)
        val keyDifferentTime = SmsFilter.buildIdempotencyKey(altSms, 1_700_000_001_000L)
        val keyDifferentBody = SmsFilter.buildIdempotencyKey("$altSms Extra", 1_700_000_000_000L)

        assertTrue(key1.matches(Regex("^sms_gcash_sha256_[0-9a-f]{64}$")))
        assertEquals(key1, key1Repeat)
        assertNotEquals(key1, keyDifferentTime)
        assertNotEquals(key1, keyDifferentBody)
    }

    @Test
    fun buildsRefNoIdempotencyKeyIgnoringTimestampAndCase() {
        val sms = "Your payment of 505 pesos to TikTok has been processed. Ref no. 012abC."
        val keyA = SmsFilter.buildIdempotencyKey(sms, 1_000L)
        val keyB = SmsFilter.buildIdempotencyKey(sms, 9_999_999L)

        assertEquals("sms_gcash_ref_012ABC", keyA)
        assertEquals(keyA, keyB)
    }

    @Test
    fun parsesPPrefixedAmountAndRefPeriodNoFormat() {
        val sms =
            "Your payment of P162.13 to TikTok Repaymen has been successfully processed on 12-23-26 11:03:12 AM. Ref. No. 076021405"
        assertTrue(SmsFilter.shouldUploadSms("GCash", sms))
        assertEquals("076021405", SmsFilter.extractRefNo(sms))
        assertEquals("sms_gcash_ref_076021405", SmsFilter.buildIdempotencyKey(sms, 1_000L))
    }

    @Test
    fun formatsIsoUtcTimestamp() {
        assertEquals("1970-01-01T00:00:00Z", SmsFilter.formatIsoUtc(0L))
    }

    @Test
    fun assembleSmsPartsConcatenatesMultipartGcashSmsAndKeepsEarliestTimestamp() {
        val parts = listOf(
            SmsPart("GCash", "Your payment of 505 pesos to TikTok repayment ", 2_000L),
            SmsPart("gcash", "has been successfully processed on 11-22-26 09:21:03 AM. Ref no. 012XYZ.", 1_500L),
        )

        val assembled = SmsFilter.assembleSmsParts(parts)
        assertEquals(1, assembled.size)
        assertEquals("GCash", assembled.first().sender)
        assertEquals(1_500L, assembled.first().timestampMillis)
        assertTrue(SmsFilter.shouldUploadSms(assembled.first().sender, assembled.first().body))
        assertEquals("012XYZ", SmsFilter.extractRefNo(assembled.first().body))
    }

    @Test
    fun assembleSmsPartsSeparatesDifferentSendersAndSkipsBlankBodies() {
        val parts = listOf(
            SmsPart("GCash", "You paid 100 pesos to Store A.", 1_000L),
            SmsPart("BDO", "Payment alert", 1_100L),
            SmsPart("2882", "   ", 1_200L),
        )

        val assembled = SmsFilter.assembleSmsParts(parts)
        assertEquals(2, assembled.size)
        assertEquals("GCash", assembled[0].sender)
        assertEquals("BDO", assembled[1].sender)
    }
}
