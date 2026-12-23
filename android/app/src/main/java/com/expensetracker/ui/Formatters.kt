package com.expensetracker.ui

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.abs

data class IsoDateRange(
    val fromIso: String,
    val toIso: String,
)

private val SHORT_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)
private val TIME_ONLY_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val MONTH_TITLE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
private val SHORT_MONTH_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM", Locale.US)
private val COMPACT_MONTH_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)
private val DAY_SAME_YEAR_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val DAY_OTHER_YEAR_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

private val PHP_INPUT_REGEX = Regex("""^\d+(?:\.\d{1,2})?$""")

/**
 * Parses a human-entered peso string (e.g. "505", "1,250.75", "₱ 89.05") into exact
 * positive centavos fitting a Postgres INT32 column. Returns null on invalid input.
 */
fun parsePhpToCentavos(raw: String): Long? {
    val cleaned = raw
        .trim()
        .replace(Regex("(?i)php"), "")
        .replace("₱", "")
        .replace(",", "")
        .replace(" ", "")
    if (!PHP_INPUT_REGEX.matches(cleaned)) return null

    val parts = cleaned.split('.')
    val pesos = parts[0].toLongOrNull() ?: return null
    val cents = when (parts.size) {
        1 -> 0L
        else -> parts[1].padEnd(2, '0').toLongOrNull() ?: return null
    }
    if (pesos > (Int.MAX_VALUE.toLong() - cents) / 100L) return null
    val total = pesos * 100L + cents
    return if (total > 0L) total else null
}

fun formatPhp(centavos: Long): String {
    val sign = if (centavos < 0) "-" else ""
    val absolute = abs(centavos)
    val pesos = absolute / 100
    val cents = absolute % 100
    return "$sign₱${String.format(Locale.US, "%,d.%02d", pesos, cents)}"
}

private fun parseInstantOrNull(isoTimestamp: String): Instant? = try {
    Instant.parse(isoTimestamp)
} catch (_: DateTimeParseException) {
    try {
        OffsetDateTime.parse(isoTimestamp).toInstant()
    } catch (_: DateTimeParseException) {
        null
    }
}

fun formatShortDate(
    isoTimestamp: String,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val instant = parseInstantOrNull(isoTimestamp) ?: return isoTimestamp
    return SHORT_DATE_FORMATTER.withZone(zoneId).format(instant)
}

fun formatTimeOnly(
    isoTimestamp: String,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val instant = parseInstantOrNull(isoTimestamp) ?: return isoTimestamp
    return TIME_ONLY_FORMATTER.withZone(zoneId).format(instant)
}

fun formatDayGroupHeader(
    isoTimestamp: String,
    today: LocalDate = LocalDate.now(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val instant = parseInstantOrNull(isoTimestamp) ?: return isoTimestamp
    val date = instant.atZone(zoneId).toLocalDate()
    return when {
        date == today -> "Today"
        date == today.minusDays(1) -> "Yesterday"
        date.year == today.year -> DAY_SAME_YEAR_FORMATTER.format(date)
        else -> DAY_OTHER_YEAR_FORMATTER.format(date)
    }
}

fun formatMonthTitle(month: YearMonth): String = MONTH_TITLE_FORMATTER.format(month)

fun formatShortMonth(month: YearMonth): String = SHORT_MONTH_FORMATTER.format(month)

fun formatCompactMonth(month: YearMonth): String = COMPACT_MONTH_FORMATTER.format(month)

fun formatRelativeShortDateTime(
    isoTimestamp: String,
    today: LocalDate = LocalDate.now(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val instant = parseInstantOrNull(isoTimestamp) ?: return isoTimestamp
    val zoned = instant.atZone(zoneId)
    val dayLabel = when {
        zoned.toLocalDate() == today -> "Today"
        zoned.toLocalDate() == today.minusDays(1) -> "Yesterday"
        zoned.year == today.year -> DAY_SAME_YEAR_FORMATTER.format(zoned.toLocalDate())
        else -> DAY_OTHER_YEAR_FORMATTER.format(zoned.toLocalDate())
    }
    return "$dayLabel · ${TIME_ONLY_FORMATTER.format(zoned)}"
}

fun dailyAverageCentavos(
    totalCentavos: Long,
    month: YearMonth,
    today: LocalDate = LocalDate.now(),
): Long {
    if (totalCentavos <= 0L) return 0L
    val currentMonth = YearMonth.from(today)
    if (month > currentMonth) return 0L
    val daysElapsed = if (month == currentMonth) today.dayOfMonth.coerceAtLeast(1) else month.lengthOfMonth()
    return Math.round(totalCentavos.toDouble() / daysElapsed.toDouble())
}

fun formatRelativeElapsed(
    epochMs: Long,
    nowMs: Long = System.currentTimeMillis(),
): String {
    val diffMs = (nowMs - epochMs).coerceAtLeast(0L)
    return when {
        diffMs < 60_000L -> "just now"
        diffMs < 3_600_000L -> "${diffMs / 60_000L}m ago"
        diffMs < 86_400_000L -> "${diffMs / 3_600_000L}h ago"
        else -> "${diffMs / 86_400_000L}d ago"
    }
}

fun monthRange(
    month: YearMonth,
    zoneId: ZoneId = ZoneId.systemDefault(),
): IsoDateRange {
    val from = month.atDay(1).atStartOfDay(zoneId)
    val to = month.plusMonths(1).atDay(1).atStartOfDay(zoneId)
    return IsoDateRange(
        fromIso = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(from),
        toIso = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(to),
    )
}

fun manualOccurredAtIso(
    yesterday: Boolean,
    now: ZonedDateTime = ZonedDateTime.now(),
): String {
    val target = if (yesterday) now.minusDays(1) else now
    return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(target)
}

fun manualOccurredAtIso(
    date: LocalDate,
    now: ZonedDateTime = ZonedDateTime.now(),
): String {
    val target = ZonedDateTime.of(date, now.toLocalTime(), now.zone)
    return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(target)
}
