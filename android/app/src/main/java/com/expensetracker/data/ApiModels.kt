package com.expensetracker.data

import org.json.JSONArray
import org.json.JSONObject

// Android's org.json.JSONObject.optString returns literal "null" for JSON null values.
internal fun JSONObject.optNullableString(key: String): String? =
    if (!has(key) || isNull(key)) null else getString(key)

internal fun JSONObject.optNullableInt(key: String): Int? =
    if (!has(key) || isNull(key)) null else getInt(key)

private fun <T> JSONArray?.mapObjects(transform: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    return List(length()) { index -> transform(getJSONObject(index)) }
}

enum class ReviewStatus {
    PENDING_REVIEW,
    CONFIRMED,
    DISMISSED;

    companion object {
        fun fromApi(value: String): ReviewStatus =
            entries.firstOrNull { it.name == value }
                ?: throw IllegalArgumentException("Unknown reviewStatus: $value")
    }
}

enum class IngestOutcome {
    CREATED,
    MATCHED,
    DUPLICATE,
    IGNORED,
    FAILED;

    companion object {
        fun fromApi(value: String): IngestOutcome =
            entries.firstOrNull { it.name == value }
                ?: throw IllegalArgumentException("Unknown ingest outcome: $value")
    }
}

data class TransactionItemDto(
    val id: Int,
    val transactionId: Int,
    val name: String,
    val quantity: Int,
    val priceCentavos: Long,
    val category: String?,
) {
    companion object {
        fun fromJson(json: JSONObject): TransactionItemDto = TransactionItemDto(
            id = json.getInt("id"),
            transactionId = json.getInt("transactionId"),
            name = json.getString("name"),
            quantity = json.getInt("quantity"),
            priceCentavos = json.getLong("priceCentavos"),
            category = json.optNullableString("category"),
        )
    }
}

data class TransactionDto(
    val id: Int,
    val amountCentavos: Long,
    val merchant: String,
    val category: String,
    val paymentMethod: String?,
    val occurredAt: String,
    val reviewStatus: ReviewStatus,
    val paymentEventId: Int?,
    val receiptEventId: Int?,
    val items: List<TransactionItemDto>,
) {
    companion object {
        fun fromJson(json: JSONObject): TransactionDto = TransactionDto(
            id = json.getInt("id"),
            amountCentavos = json.getLong("amountCentavos"),
            merchant = json.getString("merchant"),
            category = json.getString("category"),
            paymentMethod = json.optNullableString("paymentMethod"),
            occurredAt = json.getString("occurredAt"),
            reviewStatus = ReviewStatus.fromApi(json.getString("reviewStatus")),
            paymentEventId = json.optNullableInt("paymentEventId"),
            receiptEventId = json.optNullableInt("receiptEventId"),
            items = json.optJSONArray("items").mapObjects(TransactionItemDto::fromJson),
        )
    }
}

data class TransactionPageDto(
    val data: List<TransactionDto>,
    val nextCursor: String?,
) {
    companion object {
        fun fromJson(json: JSONObject): TransactionPageDto = TransactionPageDto(
            data = json.getJSONArray("data").mapObjects(TransactionDto::fromJson),
            nextCursor = json.optNullableString("nextCursor"),
        )
    }
}

data class CategorySummaryDto(
    val category: String,
    val totalCentavos: Long,
    val count: Int,
) {
    companion object {
        fun fromJson(json: JSONObject): CategorySummaryDto = CategorySummaryDto(
            category = json.getString("category"),
            totalCentavos = json.getLong("totalCentavos"),
            count = json.getInt("count"),
        )
    }
}

data class SummaryDto(
    val from: String,
    val to: String,
    val totalCentavos: Long,
    val count: Int,
    val pendingReviewCount: Int,
    val byCategory: List<CategorySummaryDto>,
) {
    companion object {
        fun fromJson(json: JSONObject): SummaryDto = SummaryDto(
            from = json.getString("from"),
            to = json.getString("to"),
            totalCentavos = json.getLong("totalCentavos"),
            count = json.getInt("count"),
            pendingReviewCount = json.getInt("pendingReviewCount"),
            byCategory = json.getJSONArray("byCategory").mapObjects(CategorySummaryDto::fromJson),
        )
    }
}

data class IngestSmsResult(
    val outcome: IngestOutcome,
    val tier: Int?,
    val rawEventId: Int?,
    val reason: String?,
    val transaction: TransactionDto?,
) {
    companion object {
        fun fromJson(json: JSONObject): IngestSmsResult = IngestSmsResult(
            outcome = IngestOutcome.fromApi(json.getString("outcome")),
            tier = json.optNullableInt("tier"),
            rawEventId = json.optNullableInt("rawEventId"),
            reason = json.optNullableString("reason"),
            transaction = if (!json.has("transaction") || json.isNull("transaction")) {
                null
            } else {
                TransactionDto.fromJson(json.getJSONObject("transaction"))
            },
        )
    }
}

data class CreateTransactionRequest(
    val amountCentavos: Long,
    val merchant: String,
    val category: String,
    val paymentMethod: String? = null,
    val occurredAtIso: String? = null,
) {
    init {
        require(amountCentavos in 1L..Int.MAX_VALUE.toLong()) {
            "amountCentavos must be a positive 32-bit integer"
        }
        require(merchant.trim().isNotEmpty()) {
            "merchant must not be blank"
        }
        require(category.trim().isNotEmpty()) {
            "category must not be blank"
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("amountCentavos", amountCentavos)
        put("merchant", merchant.trim())
        put("category", category.trim())
        paymentMethod?.trim()?.takeIf { it.isNotEmpty() }?.let { put("paymentMethod", it) }
        occurredAtIso?.trim()?.takeIf { it.isNotEmpty() }?.let { put("occurredAt", it) }
    }
}

data class TransactionPatchRequest(
    val merchant: String? = null,
    val category: String? = null,
    val reviewStatus: ReviewStatus? = null,
) {
    init {
        require(merchant != null || category != null || reviewStatus != null) {
            "At least one of merchant, category, or reviewStatus is required"
        }
        require(merchant == null || merchant.trim().isNotEmpty()) {
            "merchant must not be blank"
        }
        require(category == null || category.trim().isNotEmpty()) {
            "category must not be blank"
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        merchant?.let { put("merchant", it.trim()) }
        category?.let { put("category", it.trim()) }
        reviewStatus?.let { put("reviewStatus", it.name) }
    }
}

class ApiException(
    val statusCode: Int?,
    val serverMessage: String?,
    val isRetryable: Boolean,
    cause: Throwable? = null,
) : RuntimeException(
    buildString {
        append("API request failed")
        if (statusCode != null) append(" (HTTP $statusCode)")
        if (!serverMessage.isNullOrBlank()) append(": $serverMessage")
    },
    cause,
)
