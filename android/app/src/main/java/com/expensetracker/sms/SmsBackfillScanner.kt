package com.expensetracker.sms

import android.content.ContentResolver
import android.provider.Telephony
import com.expensetracker.data.ApiException
import com.expensetracker.data.IngestOutcome
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class SmsScanPreset(val label: String) {
    TODAY("Today"),
    LAST_7_DAYS("Last 7 Days"),
    THIS_MONTH("This Month"),
    LAST_MONTH("Last Month"),
}

data class SmsDateRange(
    val startDate: LocalDate,
    val endDateInclusive: LocalDate,
) {
    val inclusiveDays: Long
        get() = ChronoUnit.DAYS.between(startDate, endDateInclusive) + 1L
}

data class SmsScanRange(
    val fromMillis: Long,
    val toMillis: Long,
)

data class SmsCandidate(
    val sender: String?,
    val body: String,
    val timestampMillis: Long,
)

data class SmsScanSummary(
    val totalMatched: Int,
    val added: Int = 0,
    val matched: Int = 0,
    val alreadySaved: Int = 0,
    val skippedOrFailed: Int = 0,
    val lastError: String? = null,
    val cancelled: Boolean = false,
)

data class SmsScanProgress(
    val current: Int,
    val total: Int,
    val summary: SmsScanSummary,
)

/**
 * Reads historical GCash SMS from the device inbox over a bounded date range (max 31 days)
 * and uploads only messages that pass SmsFilter.shouldUploadSms sequentially with throttling.
 */
object SmsBackfillScanner {
    const val MAX_SCAN_DAYS = 31L
    const val MAX_SCAN_MILLIS = MAX_SCAN_DAYS * 24L * 60L * 60L * 1000L
    const val DEFAULT_THROTTLE_MS = 400L

    fun validateDateRange(startDate: LocalDate, endDateInclusive: LocalDate): SmsDateRange {
        if (endDateInclusive.isBefore(startDate)) {
            throw IllegalArgumentException("Start date must be on or before end date.")
        }
        val range = SmsDateRange(startDate, endDateInclusive)
        if (range.inclusiveDays > MAX_SCAN_DAYS) {
            throw IllegalArgumentException(
                "Date range cannot exceed $MAX_SCAN_DAYS days (selected ${range.inclusiveDays} days).",
            )
        }
        return range
    }

    fun validateMillisRange(fromMillis: Long, toMillis: Long): SmsScanRange {
        if (fromMillis < 0L) {
            throw IllegalArgumentException("Start timestamp must not be negative.")
        }
        if (toMillis <= fromMillis) {
            throw IllegalArgumentException("Start date must be before end date.")
        }
        if (toMillis - fromMillis > MAX_SCAN_MILLIS) {
            throw IllegalArgumentException("Date range cannot exceed $MAX_SCAN_DAYS days (1 month).")
        }
        return SmsScanRange(fromMillis, toMillis)
    }

    fun toMillisRange(
        startDate: LocalDate,
        endDateInclusive: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): SmsScanRange {
        val valid = validateDateRange(startDate, endDateInclusive)
        val fromMillis = valid.startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val toMillis = valid.endDateInclusive.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        return SmsScanRange(fromMillis, toMillis)
    }

    fun presetDateRange(
        preset: SmsScanPreset,
        today: LocalDate = LocalDate.now(),
    ): SmsDateRange = when (preset) {
        SmsScanPreset.TODAY -> SmsDateRange(today, today)
        SmsScanPreset.LAST_7_DAYS -> SmsDateRange(today.minusDays(6), today)
        SmsScanPreset.THIS_MONTH -> SmsDateRange(YearMonth.from(today).atDay(1), today)
        SmsScanPreset.LAST_MONTH -> {
            val prev = YearMonth.from(today).minusMonths(1)
            SmsDateRange(prev.atDay(1), prev.atEndOfMonth())
        }
    }

    fun queryMatchingSms(
        contentResolver: ContentResolver,
        fromMillis: Long,
        toMillis: Long,
    ): List<SmsCandidate> {
        val range = validateMillisRange(fromMillis, toMillis)
        val projection = arrayOf(
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
        )
        val selection = "${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.DATE} < ?"
        val selectionArgs = arrayOf(range.fromMillis.toString(), range.toMillis.toString())
        val sortOrder = "${Telephony.Sms.DATE} ASC"

        val candidates = mutableListOf<SmsCandidate>()
        contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder,
        )?.use { cursor ->
            val addressIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
            val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
            val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
            if (addressIdx < 0 || bodyIdx < 0 || dateIdx < 0) return emptyList()

            while (cursor.moveToNext()) {
                val sender = cursor.getString(addressIdx)
                // Check sender before touching body so personal/non-GCash SMS are never read.
                if (!SmsFilter.isGcashSender(sender)) continue
                val body = cursor.getString(bodyIdx)
                if (!SmsFilter.shouldUploadSms(sender, body)) continue
                val timestampMillis = cursor.getLong(dateIdx)
                candidates.add(
                    SmsCandidate(
                        sender = sender,
                        body = body,
                        timestampMillis = timestampMillis,
                    ),
                )
            }
        }
        return candidates
    }

    fun aggregateOutcome(
        summary: SmsScanSummary,
        outcome: IngestOutcome,
        reason: String? = null,
    ): SmsScanSummary = when (outcome) {
        IngestOutcome.CREATED -> summary.copy(added = summary.added + 1)
        IngestOutcome.MATCHED -> summary.copy(matched = summary.matched + 1)
        IngestOutcome.DUPLICATE -> summary.copy(alreadySaved = summary.alreadySaved + 1)
        IngestOutcome.IGNORED -> summary.copy(skippedOrFailed = summary.skippedOrFailed + 1)
        IngestOutcome.FAILED -> summary.copy(
            skippedOrFailed = summary.skippedOrFailed + 1,
            lastError = reason?.takeIf { it.isNotBlank() } ?: summary.lastError,
        )
    }

    suspend fun runBackfill(
        candidates: List<SmsCandidate>,
        throttleDelayMs: Long = DEFAULT_THROTTLE_MS,
        onProgress: (SmsScanProgress) -> Unit = {},
        upload: suspend (rawSms: String, receivedAtIso: String, idempotencyKey: String) -> Pair<IngestOutcome, String?>,
        delayFn: suspend (Long) -> Unit = { delay(it) },
    ): SmsScanSummary {
        var summary = SmsScanSummary(totalMatched = candidates.size)
        if (candidates.isEmpty()) return summary

        for ((index, candidate) in candidates.withIndex()) {
            if (index > 0 && throttleDelayMs > 0L) {
                delayFn(throttleDelayMs)
            }
            onProgress(SmsScanProgress(current = index + 1, total = candidates.size, summary = summary))

            val receivedAtIso = SmsFilter.formatIsoUtc(candidate.timestampMillis)
            val idempotencyKey = SmsFilter.buildIdempotencyKey(candidate.body, candidate.timestampMillis)
            summary = try {
                val (outcome, reason) = upload(candidate.body, receivedAtIso, idempotencyKey)
                aggregateOutcome(summary, outcome, reason)
            } catch (e: ApiException) {
                if (e.statusCode == 401 || e.statusCode == 403) {
                    val remaining = candidates.size - index
                    return summary.copy(
                        skippedOrFailed = summary.skippedOrFailed + remaining,
                        lastError = e.message,
                    )
                }
                summary.copy(
                    skippedOrFailed = summary.skippedOrFailed + 1,
                    lastError = e.message,
                )
            }
            onProgress(SmsScanProgress(current = index + 1, total = candidates.size, summary = summary))
        }
        return summary
    }
}
