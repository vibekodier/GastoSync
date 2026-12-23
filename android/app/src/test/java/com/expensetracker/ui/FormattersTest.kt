package com.expensetracker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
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
    fun formatShortDateAndTimeFormatUtcAndOffset() {
        val manila = ZoneId.of("Asia/Manila")
        assertEquals("Nov 22, 9:21 AM", formatShortDate("2026-11-22T01:21:03.000Z", manila))
        assertEquals("Nov 22, 9:21 AM", formatShortDate("2026-11-22T09:21:03+08:00", manila))
        assertEquals("9:21 AM", formatTimeOnly("2026-11-22T01:21:03.000Z", manila))
        assertEquals("not-a-date", formatShortDate("not-a-date", manila))
    }

    @Test
    fun monthRangeAndTitlesHandleYearRollover() {
        val manila = ZoneId.of("Asia/Manila")
        val dec2025 = YearMonth.of(2025, 12)
        val decRange = monthRange(dec2025, manila)
        assertEquals("2025-12-01T00:00:00+08:00", decRange.fromIso)
        assertEquals("2026-01-01T00:00:00+08:00", decRange.toIso)

        val jan2026 = YearMonth.of(2026, 1)
        val janRange = monthRange(jan2026, manila)
        assertEquals("2026-01-01T00:00:00+08:00", janRange.fromIso)
        assertEquals("2026-02-01T00:00:00+08:00", janRange.toIso)

        assertEquals("December 2025", formatMonthTitle(dec2025))
        assertEquals("Dec", formatShortMonth(dec2025))
    }

    @Test
    fun formatDayGroupHeaderHandlesTodayYesterdaySameYearAndPriorYear() {
        val manila = ZoneId.of("Asia/Manila")
        val today = LocalDate.of(2026, 12, 23)
        assertEquals("Today", formatDayGroupHeader("2026-12-23T01:00:00.000Z", today, manila))
        assertEquals("Yesterday", formatDayGroupHeader("2026-12-22T08:00:00+08:00", today, manila))
        assertEquals("Dec 19", formatDayGroupHeader("2026-12-19T08:00:00+08:00", today, manila))
        assertEquals("Nov 5, 2025", formatDayGroupHeader("2025-11-05T08:00:00+08:00", today, manila))
    }

    @Test
    fun manualOccurredAtIsoSupportsTodayAndYesterday() {
        val manila = ZoneId.of("Asia/Manila")
        val now = ZonedDateTime.of(2026, 12, 23, 9, 30, 0, 0, manila)
        assertEquals("2026-12-23T09:30:00+08:00", manualOccurredAtIso(yesterday = false, now = now))
        assertEquals("2026-12-22T09:30:00+08:00", manualOccurredAtIso(yesterday = true, now = now))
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

    @Test
    fun formatCompactMonthFormatsShortMonthAndYear() {
        assertEquals("Dec 2026", formatCompactMonth(YearMonth.of(2026, 12)))
        assertEquals("Jan 2027", formatCompactMonth(YearMonth.of(2027, 1)))
    }

    @Test
    fun formatRelativeShortDateTimeHandlesTodayYesterdayAndDates() {
        val manila = ZoneId.of("Asia/Manila")
        val today = LocalDate.of(2026, 12, 23)
        assertEquals("Today · 2:14 PM", formatRelativeShortDateTime("2026-12-23T14:14:00+08:00", today, manila))
        assertEquals("Yesterday · 9:05 AM", formatRelativeShortDateTime("2026-12-22T09:05:00+08:00", today, manila))
        assertEquals("Dec 15 · 8:35 AM", formatRelativeShortDateTime("2026-12-15T08:35:00+08:00", today, manila))
        assertEquals("Nov 5, 2025 · 6:00 PM", formatRelativeShortDateTime("2025-11-05T18:00:00+08:00", today, manila))
        assertEquals("bad-ts", formatRelativeShortDateTime("bad-ts", today, manila))
    }

    @Test
    fun dailyAverageCentavosHandlesCurrentPastFutureAndZero() {
        val today = LocalDate.of(2026, 12, 23)
        assertEquals(55373L, dailyAverageCentavos(1_273_586L, YearMonth.of(2026, 12), today))
        assertEquals(1000L, dailyAverageCentavos(30_000L, YearMonth.of(2026, 11), today))
        assertEquals(0L, dailyAverageCentavos(50_000L, YearMonth.of(2027, 1), today))
        assertEquals(0L, dailyAverageCentavos(0L, YearMonth.of(2026, 12), today))
    }

    @Test
    fun manualOccurredAtIsoSupportsLocalDate() {
        val manila = ZoneId.of("Asia/Manila")
        val now = ZonedDateTime.of(2026, 12, 23, 9, 30, 0, 0, manila)
        assertEquals("2026-12-18T09:30:00+08:00", manualOccurredAtIso(LocalDate.of(2026, 12, 18), now))
        assertEquals("2026-12-23T09:30:00+08:00", manualOccurredAtIso(LocalDate.of(2026, 12, 23), now))
    }

    @Test
    fun formatRelativeElapsedFormatsMinutesHoursAndDays() {
        val now = 10_000_000L
        assertEquals("just now", formatRelativeElapsed(now - 30_000L, now))
        assertEquals("2m ago", formatRelativeElapsed(now - 120_000L, now))
        assertEquals("3h ago", formatRelativeElapsed(now - 10_800_000L, now))
        assertEquals("2d ago", formatRelativeElapsed(now - 172_800_000L, now))
    }
}
