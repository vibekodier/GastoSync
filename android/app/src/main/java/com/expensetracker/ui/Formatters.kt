package com.expensetracker.ui

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.abs

enum class SummaryPeriod(val label: String) {
    THIS_MONTH("This Month"),
    LAST_MONTH("Last Month"),
}

data class IsoDateRange(
    val fromIso: String,
    val toIso: String,
)

private val SHORT_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)

fun formatPhp(centavos: Long): String {
    val sign = if (centavos < 0) "-" else ""
    val absolute = abs(centavos)
    val pesos = absolute / 100
    val cents = absolute % 100
    return "$sign₱${String.format(Locale.US, "%,d.%02d", pesos, cents)}"
}

fun formatShortDate(
    isoTimestamp: String,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val instant = try {
        Instant.parse(isoTimestamp)
    } catch (_: DateTimeParseException) {
        try {
            OffsetDateTime.parse(isoTimestamp).toInstant()
        } catch (_: DateTimeParseException) {
            return isoTimestamp
        }
    }
    return SHORT_DATE_FORMATTER.withZone(zoneId).format(instant)
}

fun monthRange(
    period: SummaryPeriod,
    now: ZonedDateTime = ZonedDateTime.now(),
): IsoDateRange {
    val monthStart = now.toLocalDate().withDayOfMonth(1).atStartOfDay(now.zone)
    val (from, to) = when (period) {
        SummaryPeriod.THIS_MONTH -> monthStart to monthStart.plusMonths(1)
        SummaryPeriod.LAST_MONTH -> monthStart.minusMonths(1) to monthStart
    }
    return IsoDateRange(
        fromIso = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(from),
        toIso = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(to),
    )
}
