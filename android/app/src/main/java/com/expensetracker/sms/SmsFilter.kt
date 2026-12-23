package com.expensetracker.sms

import java.security.MessageDigest
import java.time.Instant

data class SmsPart(
    val sender: String?,
    val body: String,
    val timestampMillis: Long,
)

data class AssembledSms(
    val sender: String?,
    val body: String,
    val timestampMillis: Long,
)

/**
 * Mirrors backend/src/parsers/pipeline.ts and gcash.ts so OTPs, MPIN alerts,
 * incoming transfers, and non-GCash messages are never queued for upload.
 */
object SmsFilter {
    private val WHITESPACE = Regex("""\s+""")

    private val BLOCKED_SENSITIVE_OR_NON_EXPENSE = Regex(
        """\b(?:otp|one-time|mpin|pin|password|passcode|authentication\s+code|verification\s+code|security\s+code|do\s+not\s+share|never\s+share|cvv|card\s+number|you(?:'ve|\s+have)?\s+received|failed|declined|unsuccessful|cancell?ed)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val PAYMENT_SIGNAL = Regex(
        """\b(?:payment|paid|you(?:'ve|\s+have)?\s+sent)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val AMOUNT_OR_REF_SIGNAL = Regex(
        """(?:₱\s*\d|\b(?:PHP|PhP|P)\s*\d|\b\d[\d,]*(?:\.\d{1,2})?\s*pesos?\b|Ref\.?(?:\s*no\.?|\s*#)\s*[A-Za-z0-9]+)""",
        RegexOption.IGNORE_CASE,
    )

    private val REF_NO_PATTERN = Regex(
        """Ref\.?(?:\s*no\.?|\s*#)\s*([A-Za-z0-9]+)""",
        RegexOption.IGNORE_CASE,
    )

    fun assembleSmsParts(parts: List<SmsPart>): List<AssembledSms> {
        val grouped = LinkedHashMap<String, MutableList<SmsPart>>()
        for (part in parts) {
            val key = part.sender?.trim()?.lowercase().orEmpty()
            grouped.getOrPut(key) { mutableListOf() }.add(part)
        }
        return grouped.values.mapNotNull { group ->
            val combinedBody = group.joinToString(separator = "") { it.body }
            if (combinedBody.isBlank()) {
                null
            } else {
                AssembledSms(
                    sender = group.firstOrNull { it.sender != null }?.sender,
                    body = combinedBody,
                    timestampMillis = group.minOf { it.timestampMillis },
                )
            }
        }
    }

    fun isGcashSender(sender: String?): Boolean {
        val normalized = sender?.trim() ?: return false
        return normalized.equals("GCash", ignoreCase = true) || normalized == "2882"
    }

    fun shouldUploadSms(sender: String?, body: String?): Boolean {
        if (!isGcashSender(sender) || body.isNullOrBlank()) {
            return false
        }
        val trimmed = body.trim()
        if (BLOCKED_SENSITIVE_OR_NON_EXPENSE.containsMatchIn(trimmed)) {
            return false
        }
        return PAYMENT_SIGNAL.containsMatchIn(trimmed) && AMOUNT_OR_REF_SIGNAL.containsMatchIn(trimmed)
    }

    fun extractRefNo(rawSms: String): String? {
        val normalized = rawSms.replace(WHITESPACE, " ").trim()
        return REF_NO_PATTERN.find(normalized)?.groupValues?.getOrNull(1)?.uppercase()
    }

    fun buildIdempotencyKey(rawSms: String, receivedAtMillis: Long): String {
        val ref = extractRefNo(rawSms)
        if (ref != null) {
            return "sms_gcash_ref_$ref".take(255)
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$receivedAtMillis\n${rawSms.trim()}".toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "sms_gcash_sha256_$hex"
    }

    fun formatIsoUtc(epochMillis: Long): String = Instant.ofEpochMilli(epochMillis).toString()
}
