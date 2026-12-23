package com.expensetracker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class FormattersTest {
    @Test
    fun formatPhpFormatsPositiveNegativeAndZeroAmounts() {
        assertEquals("₱0.00", formatPhp(0L))
        assertEquals("₱0.05", formatPhp(5L))
        assertEquals("₱505.00", formatPhp(50500L))
        assertEquals("₱1,234.56", formatPhp(123456L))
        assertEquals("-₱2.50", formatPhp(-250L))
    }

    @Test
    fun formatShortDateFormatsUtcAndOffsetAndFallsBackOnInvalid() {
        val manila = ZoneId.of("Asia/Manila")
        assertEquals("Nov 22, 9:21 AM", formatShortDate("2026-11-22T01:21:03.000Z", manila))
        assertEquals("Nov 22, 9:21 AM", formatShortDate("2026-11-22T09:21:03+08:00", manila))
        assertEquals("not-a-date", formatShortDate("not-a-date", manila))
    }

    @Test
    fun monthRangeHandlesThisMonthAndYearRollover() {
        val manila = ZoneId.of("Asia/Manila")
        val midJanuary = ZonedDateTime.of(2026, 1, 15, 10, 30, 0, 0, manila)

        val thisMonth = monthRange(SummaryPeriod.THIS_MONTH, midJanuary)
        assertEquals("2026-01-01T00:00:00+08:00", thisMonth.fromIso)
        assertEquals("2026-02-01T00:00:00+08:00", thisMonth.toIso)

        val lastMonth = monthRange(SummaryPeriod.LAST_MONTH, midJanuary)
        assertEquals("2025-12-01T00:00:00+08:00", lastMonth.fromIso)
        assertEquals("2026-01-01T00:00:00+08:00", lastMonth.toIso)
    }

    @Test
    fun parsePhpToCentavosHandlesValidAndRejectsInvalidInputs() {
        assertEquals(50500L, parsePhpToCentavos("505"))
        assertEquals(50550L, parsePhpToCentavos("505.5"))
        assertEquals(125075L, parsePhpToCentavos("1,250.75"))
        assertEquals(8905L, parsePhpToCentavos("₱ 89.05"))
        assertEquals(12000L, parsePhpToCentavos("PHP 120.00"))

        assertNull(parsePhpToCentavos(""))
        assertNull(parsePhpToCentavos("   "))
        assertNull(parsePhpToCentavos("0"))
        assertNull(parsePhpToCentavos("0.00"))
        assertNull(parsePhpToCentavos("-5"))
        assertNull(parsePhpToCentavos("12.345"))
        assertNull(parsePhpToCentavos("abc"))
        assertNull(parsePhpToCentavos("99999999999"))
    }
}
