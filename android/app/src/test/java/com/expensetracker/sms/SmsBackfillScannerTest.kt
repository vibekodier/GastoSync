package com.expensetracker.sms

import com.expensetracker.data.ApiException
import com.expensetracker.data.IngestOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class SmsBackfillScannerTest {
    private val manila = ZoneId.of("Asia/Manila")

    @Test
    fun validateMillisRangeAllowsUpTo31DaysAndRejectsBoundaries() {
        val base = 1_700_000_000_000L
        val oneMs = SmsBackfillScanner.validateMillisRange(base, base + 1L)
        assertEquals(base, oneMs.fromMillis)
        assertEquals(base + 1L, oneMs.toMillis)

        val exact31 = SmsBackfillScanner.validateMillisRange(base, base + SmsBackfillScanner.MAX_SCAN_MILLIS)
        assertEquals(SmsBackfillScanner.MAX_SCAN_MILLIS, exact31.toMillis - exact31.fromMillis)

        val invalidRanges = listOf(
            -1L to 100L,
            base to base,
            base + 10L to base,
            base to base + SmsBackfillScanner.MAX_SCAN_MILLIS + 1L,
        )
        for ((from, to) in invalidRanges) {
            try {
                SmsBackfillScanner.validateMillisRange(from, to)
                fail("Expected IllegalArgumentException for [$from, $to)")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun validateDateRangeAndToMillisRangeEnforce31DaysAndManilaBounds() {
        val valid = SmsBackfillScanner.toMillisRange(
            startDate = LocalDate.of(2026, 12, 1),
            endDateInclusive = LocalDate.of(2026, 12, 31),
            zoneId = manila,
        )
        assertEquals(SmsBackfillScanner.MAX_SCAN_MILLIS, valid.toMillis - valid.fromMillis)
        assertEquals(
            LocalDate.of(2026, 12, 1).atStartOfDay(manila).toInstant().toEpochMilli(),
            valid.fromMillis,
        )
        assertEquals(
            LocalDate.of(2027, 1, 1).atStartOfDay(manila).toInstant().toEpochMilli(),
            valid.toMillis,
        )

        val sameDay = SmsBackfillScanner.toMillisRange(
            startDate = LocalDate.of(2026, 12, 23),
            endDateInclusive = LocalDate.of(2026, 12, 23),
            zoneId = manila,
        )
        assertEquals(86_400_000L, sameDay.toMillis - sameDay.fromMillis)

        val invalid = listOf(
            LocalDate.of(2026, 12, 10) to LocalDate.of(2026, 12, 9),
            LocalDate.of(2026, 1, 1) to LocalDate.of(2026, 2, 1),
        )
        for ((start, end) in invalid) {
            try {
                SmsBackfillScanner.validateDateRange(start, end)
                fail("Expected IllegalArgumentException for $start..$end")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun presetDateRangeHandlesMonthRolloverAndLeapYear() {
        val jan15 = LocalDate.of(2026, 1, 15)
        assertEquals(
            SmsDateRange(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 15)),
            SmsBackfillScanner.presetDateRange(SmsScanPreset.TODAY, jan15),
        )
        assertEquals(
            SmsDateRange(LocalDate.of(2026, 1, 9), LocalDate.of(2026, 1, 15)),
            SmsBackfillScanner.presetDateRange(SmsScanPreset.LAST_7_DAYS, jan15),
        )
        assertEquals(
            SmsDateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 15)),
            SmsBackfillScanner.presetDateRange(SmsScanPreset.THIS_MONTH, jan15),
        )
        assertEquals(
            SmsDateRange(LocalDate.of(2025, 12, 1), LocalDate.of(2025, 12, 31)),
            SmsBackfillScanner.presetDateRange(SmsScanPreset.LAST_MONTH, jan15),
        )

        val mar1Leap = LocalDate.of(2024, 3, 1)
        val lastMonthLeap = SmsBackfillScanner.presetDateRange(SmsScanPreset.LAST_MONTH, mar1Leap)
        assertEquals(SmsDateRange(LocalDate.of(2024, 2, 1), LocalDate.of(2024, 2, 29)), lastMonthLeap)
        assertEquals(29L, lastMonthLeap.inclusiveDays)
    }

    @Test
    fun aggregateOutcomeCountsAllOutcomesAndPreservesFailureReason() {
        var summary = SmsScanSummary(totalMatched = 5)
        summary = SmsBackfillScanner.aggregateOutcome(summary, IngestOutcome.CREATED)
        summary = SmsBackfillScanner.aggregateOutcome(summary, IngestOutcome.MATCHED)
        summary = SmsBackfillScanner.aggregateOutcome(summary, IngestOutcome.DUPLICATE)
        summary = SmsBackfillScanner.aggregateOutcome(summary, IngestOutcome.IGNORED)
        summary = SmsBackfillScanner.aggregateOutcome(summary, IngestOutcome.FAILED, "Tier 2 returned null")

        assertEquals(1, summary.added)
        assertEquals(1, summary.matched)
        assertEquals(1, summary.alreadySaved)
        assertEquals(2, summary.skippedOrFailed)
        assertEquals("Tier 2 returned null", summary.lastError)
    }

    @Test
    fun runBackfillUploadsSequentiallyWithThrottleAndAggregatesResults() = runBlocking {
        val candidates = listOf(
            SmsCandidate("GCash", "Your payment of 100 pesos to Store A. Ref no. AAA111.", 1_000L),
            SmsCandidate("GCash", "Your payment of 200 pesos to Store B. Ref no. BBB222.", 2_000L),
            SmsCandidate("GCash", "Your payment of 300 pesos to Store C. Ref no. CCC333.", 3_000L),
            SmsCandidate("GCash", "Your payment of 400 pesos to Store D. Ref no. DDD444.", 4_000L),
            SmsCandidate("GCash", "Your payment of 500 pesos to Store E. Ref no. EEE555.", 5_000L),
        )
        val keys = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val progressSteps = mutableListOf<Pair<Int, Int>>()

        val summary = SmsBackfillScanner.runBackfill(
            candidates = candidates,
            throttleDelayMs = 350L,
            onProgress = { progressSteps.add(it.current to it.total) },
            upload = { _, _, key ->
                keys.add(key)
                when (keys.size) {
                    1 -> IngestOutcome.CREATED to null
                    2 -> IngestOutcome.MATCHED to null
                    3 -> IngestOutcome.DUPLICATE to "IDEMPOTENCY_KEY"
                    4 -> IngestOutcome.IGNORED to "BLOCKLIST"
                    else -> throw ApiException(statusCode = 503, serverMessage = "cold start", isRetryable = true)
                }
            },
            delayFn = { delays.add(it) },
        )

        assertEquals(
            listOf(
                "sms_gcash_ref_AAA111",
                "sms_gcash_ref_BBB222",
                "sms_gcash_ref_CCC333",
                "sms_gcash_ref_DDD444",
                "sms_gcash_ref_EEE555",
            ),
            keys,
        )
        assertEquals(listOf(350L, 350L, 350L, 350L), delays)
        assertEquals(5, summary.totalMatched)
        assertEquals(1, summary.added)
        assertEquals(1, summary.matched)
        assertEquals(1, summary.alreadySaved)
        assertEquals(2, summary.skippedOrFailed)
        assertTrue(summary.lastError?.contains("503") == true)
        assertEquals(1 to 5, progressSteps.first())
        assertEquals(5 to 5, progressSteps.last())
    }

    @Test
    fun runBackfillStopsEarlyOnUnauthorizedAndHandlesEmptyList() = runBlocking {
        val empty = SmsBackfillScanner.runBackfill(
            candidates = emptyList(),
            upload = { _, _, _ -> throw AssertionError("should not upload") },
        )
        assertEquals(0, empty.totalMatched)
        assertNull(empty.lastError)

        val candidates = listOf(
            SmsCandidate("GCash", "Your payment of 100 pesos to A. Ref no. AAA.", 1_000L),
            SmsCandidate("GCash", "Your payment of 200 pesos to B. Ref no. BBB.", 2_000L),
            SmsCandidate("GCash", "Your payment of 300 pesos to C. Ref no. CCC.", 3_000L),
        )
        var calls = 0
        val summary = SmsBackfillScanner.runBackfill(
            candidates = candidates,
            throttleDelayMs = 400L,
            upload = { _, _, _ ->
                calls++
                throw ApiException(statusCode = 401, serverMessage = "Invalid API key", isRetryable = false)
            },
            delayFn = { fail("should not delay after 401") },
        )
        assertEquals(1, calls)
        assertEquals(3, summary.skippedOrFailed)
        assertTrue(summary.lastError?.contains("401") == true)
    }
}
