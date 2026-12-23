package com.expensetracker.data

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

class ExpenseTrackerApiClientTest {
    private lateinit var server: HttpServer
    private lateinit var client: ExpenseTrackerApiClient
    private val lastMethod = AtomicReference<String>()
    private val lastRawUri = AtomicReference<String>()
    private val lastApiKey = AtomicReference<String>()
    private val lastBody = AtomicReference<String>()

    @Volatile
    private var nextStatus: Int = 200

    @Volatile
    private var nextResponseBody: String = "{}"

    @Volatile
    private var nextLocation: String? = null

    private val stealHits = java.util.concurrent.atomic.AtomicInteger(0)

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            handle(exchange)
        }
        server.start()
        val port = server.address.port
        client = ExpenseTrackerApiClient(
            baseUrl = "http://127.0.0.1:$port",
            apiKey = "test-secret-key",
        )
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun handle(exchange: HttpExchange) {
        if (exchange.requestURI.path == "/steal") {
            stealHits.incrementAndGet()
        }
        lastMethod.set(exchange.requestMethod)
        lastRawUri.set(exchange.requestURI.toString())
        lastApiKey.set(exchange.requestHeaders.getFirst("x-api-key"))
        // Always drain request body before responding to avoid socket resets on Windows.
        val bodyBytes = exchange.requestBody.readBytes()
        lastBody.set(bodyBytes.toString(Charsets.UTF_8))

        val responseBytes = nextResponseBody.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        nextLocation?.let { exchange.responseHeaders.add("Location", it) }
        exchange.sendResponseHeaders(nextStatus, responseBytes.size.toLong())
        exchange.responseBody.use { it.write(responseBytes) }
    }

    @Test
    fun ingestSmsHandlesCreatedDuplicateAndAcceptedFailed() {
        nextStatus = 201
        nextResponseBody = """
            {
              "outcome": "CREATED",
              "tier": 2,
              "rawEventId": 10,
              "transaction": {
                "id": 42,
                "amountCentavos": 50500,
                "merchant": "TikTok repayment",
                "category": "Uncategorized",
                "paymentMethod": "GCash",
                "occurredAt": "2026-11-22T01:21:03.000Z",
                "reviewStatus": "PENDING_REVIEW",
                "paymentEventId": 10,
                "receiptEventId": null,
                "items": []
              }
            }
        """.trimIndent()

        val created = client.ingestSms(
            rawSms = "Your payment of 505 pesos to TikTok repayment...",
            receivedAtIso = "2026-11-22T01:21:05Z",
            idempotencyKey = "sms_gcash_ref_012ABC",
        )

        assertEquals("POST", lastMethod.get())
        assertEquals("/api/ingest/sms", lastRawUri.get())
        assertEquals("test-secret-key", lastApiKey.get())
        val sentJson = JSONObject(lastBody.get())
        assertEquals("Your payment of 505 pesos to TikTok repayment...", sentJson.getString("rawSms"))
        assertEquals("2026-11-22T01:21:05Z", sentJson.getString("receivedAt"))
        assertEquals("sms_gcash_ref_012ABC", sentJson.getString("idempotencyKey"))

        assertEquals(IngestOutcome.CREATED, created.outcome)
        assertEquals(2, created.tier)
        assertEquals(10, created.rawEventId)
        assertEquals(42, created.transaction?.id)
        assertEquals(50500L, created.transaction?.amountCentavos)
        assertNull(created.transaction?.receiptEventId)

        nextStatus = 200
        nextResponseBody = """{"outcome":"DUPLICATE","reason":"IDEMPOTENCY_KEY","rawEventId":10}"""
        val duplicate = client.ingestSms("msg", "2026-11-22T01:21:05Z", "sms_gcash_ref_012ABC")
        assertEquals(IngestOutcome.DUPLICATE, duplicate.outcome)
        assertEquals("IDEMPOTENCY_KEY", duplicate.reason)
        assertNull(duplicate.transaction)

        nextStatus = 202
        nextResponseBody = """{"outcome":"FAILED","reason":"Tier 2 returned null","rawEventId":11}"""
        val failed = client.ingestSms("msg", "2026-11-22T01:21:05Z", "sms_gcash_sha256_abc")
        assertEquals(IngestOutcome.FAILED, failed.outcome)
        assertEquals(11, failed.rawEventId)
        assertEquals("Tier 2 returned null", failed.reason)
    }

    @Test
    fun listTransactionsEncodesQueryParamsAndPreservesJsonNulls() {
        nextStatus = 200
        nextResponseBody = """
            {
              "data": [
                {
                  "id": 7,
                  "amountCentavos": 19900,
                  "merchant": "Shopee",
                  "category": "Shopping",
                  "paymentMethod": null,
                  "occurredAt": "2026-11-20T05:00:00.000Z",
                  "reviewStatus": "PENDING_REVIEW",
                  "paymentEventId": null,
                  "receiptEventId": 3,
                  "items": [
                    {
                      "id": 1,
                      "transactionId": 7,
                      "name": "USB Cable",
                      "quantity": 2,
                      "priceCentavos": 9950,
                      "category": null
                    }
                  ]
                }
              ],
              "nextCursor": null
            }
        """.trimIndent()

        val page = client.listTransactions(
            status = ReviewStatus.PENDING_REVIEW,
            fromIso = "2026-11-01T00:00:00+08:00",
            toIso = "2026-12-01T00:00:00+08:00",
            limit = 20,
            cursor = "1700000000000_8",
        )

        assertEquals("GET", lastMethod.get())
        val uri = lastRawUri.get()
        assertTrue(uri.startsWith("/api/transactions?"))
        assertTrue(uri.contains("status=PENDING_REVIEW"))
        assertTrue(uri.contains("from=2026-11-01T00%3A00%3A00%2B08%3A00"))
        assertTrue(uri.contains("to=2026-12-01T00%3A00%3A00%2B08%3A00"))
        assertTrue(uri.contains("limit=20"))
        assertTrue(uri.contains("cursor=1700000000000_8"))

        assertEquals(1, page.data.size)
        assertNull(page.nextCursor)
        val tx = page.data.first()
        assertNull(tx.paymentMethod)
        assertNull(tx.paymentEventId)
        assertEquals(3, tx.receiptEventId)
        assertEquals(1, tx.items.size)
        assertNull(tx.items.first().category)
    }

    @Test
    fun patchTransactionSendsOnlyProvidedFieldsAndValidatesNonEmptyPatch() {
        nextStatus = 200
        nextResponseBody = """
            {
              "id": 42,
              "amountCentavos": 50500,
              "merchant": "TikTok",
              "category": "Food",
              "paymentMethod": "GCash",
              "occurredAt": "2026-11-22T01:21:03.000Z",
              "reviewStatus": "CONFIRMED",
              "paymentEventId": 10,
              "receiptEventId": null,
              "items": []
            }
        """.trimIndent()

        val updated = client.patchTransaction(
            id = 42,
            patch = TransactionPatchRequest(
                category = " Food ",
                reviewStatus = ReviewStatus.CONFIRMED,
            ),
        )

        assertEquals("PATCH", lastMethod.get())
        assertEquals("/api/transactions/42", lastRawUri.get())
        val sentJson = JSONObject(lastBody.get())
        assertFalse(sentJson.has("merchant"))
        assertEquals("Food", sentJson.getString("category"))
        assertEquals("CONFIRMED", sentJson.getString("reviewStatus"))
        assertEquals(ReviewStatus.CONFIRMED, updated.reviewStatus)
        assertEquals("Food", updated.category)

        try {
            TransactionPatchRequest()
            fail("Expected IllegalArgumentException for empty patch")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun getSummaryParsesTotalsAndCategoryBreakdown() {
        nextStatus = 200
        nextResponseBody = """
            {
              "from": "2026-11-01T00:00:00.000Z",
              "to": "2026-12-01T00:00:00.000Z",
              "totalCentavos": 125000,
              "count": 3,
              "pendingReviewCount": 1,
              "byCategory": [
                {"category": "Food", "totalCentavos": 75000, "count": 2},
                {"category": "Shopping", "totalCentavos": 50000, "count": 1}
              ]
            }
        """.trimIndent()

        val summary = client.getSummary("2026-11-01T00:00:00Z", "2026-12-01T00:00:00Z")

        assertEquals("GET", lastMethod.get())
        assertTrue(lastRawUri.get().startsWith("/api/summary?"))
        assertEquals(125000L, summary.totalCentavos)
        assertEquals(3, summary.count)
        assertEquals(1, summary.pendingReviewCount)
        assertEquals(2, summary.byCategory.size)
        assertEquals("Food", summary.byCategory.first().category)
    }

    @Test
    fun errorStatusCodesMapRetryabilityAccurately() {
        val nonRetryable = listOf(400, 401)
        for (code in nonRetryable) {
            nextStatus = code
            nextResponseBody = """{"error":"bad request or unauthorized"}"""
            try {
                client.getSummary("2026-11-01T00:00:00Z", "2026-12-01T00:00:00Z")
                fail("Expected ApiException for HTTP $code")
            } catch (e: ApiException) {
                assertEquals(code, e.statusCode)
                assertFalse("HTTP $code should not be retryable", e.isRetryable)
                assertEquals("bad request or unauthorized", e.serverMessage)
            }
        }

        val retryable = listOf(429, 503)
        for (code in retryable) {
            nextStatus = code
            nextResponseBody = """{"error":"try again later"}"""
            try {
                client.getSummary("2026-11-01T00:00:00Z", "2026-12-01T00:00:00Z")
                fail("Expected ApiException for HTTP $code")
            } catch (e: ApiException) {
                assertEquals(code, e.statusCode)
                assertTrue("HTTP $code should be retryable", e.isRetryable)
            }
        }
    }

    @Test
    fun doesNotFollowRedirectsToPreventApiKeyLeak() {
        val port = server.address.port
        nextStatus = 302
        nextLocation = "http://127.0.0.1:$port/steal"
        nextResponseBody = ""
        stealHits.set(0)

        try {
            client.getSummary("2026-11-01T00:00:00Z", "2026-12-01T00:00:00Z")
            fail("Expected ApiException for HTTP 302 redirect")
        } catch (e: ApiException) {
            assertEquals(302, e.statusCode)
            assertFalse(e.isRetryable)
            assertEquals(0, stealHits.get())
        }
    }

    @Test
    fun createTransactionPostsPayloadAndParses201Response() {
        nextStatus = 201
        nextResponseBody = """
            {
              "id": 99,
              "amountCentavos": 25000,
              "merchant": "Jollibee",
              "category": "Food",
              "paymentMethod": "Cash",
              "occurredAt": "2026-11-22T04:00:00.000Z",
              "reviewStatus": "CONFIRMED",
              "paymentEventId": null,
              "receiptEventId": null,
              "items": []
            }
        """.trimIndent()

        val created = client.createTransaction(
            CreateTransactionRequest(
                amountCentavos = 25000L,
                merchant = "  Jollibee  ",
                category = " Food ",
                paymentMethod = " Cash ",
            ),
        )

        assertEquals("POST", lastMethod.get())
        assertEquals("/api/transactions", lastRawUri.get())
        assertEquals("test-secret-key", lastApiKey.get())
        val sentJson = JSONObject(lastBody.get())
        assertEquals(25000L, sentJson.getLong("amountCentavos"))
        assertEquals("Jollibee", sentJson.getString("merchant"))
        assertEquals("Food", sentJson.getString("category"))
        assertEquals("Cash", sentJson.getString("paymentMethod"))

        assertEquals(99, created.id)
        assertEquals(25000L, created.amountCentavos)
        assertEquals("Jollibee", created.merchant)
        assertEquals("Food", created.category)
        assertEquals("Cash", created.paymentMethod)
        assertEquals(ReviewStatus.CONFIRMED, created.reviewStatus)
        assertNull(created.paymentEventId)
        assertNull(created.receiptEventId)
    }

    @Test
    fun deleteTransactionHandles204And404AndRejectsInvalidId() {
        nextStatus = 204
        nextResponseBody = ""

        client.deleteTransaction(42)

        assertEquals("DELETE", lastMethod.get())
        assertEquals("/api/transactions/42", lastRawUri.get())
        assertEquals("test-secret-key", lastApiKey.get())

        nextStatus = 404
        nextResponseBody = """{"error":"Transaction not found"}"""
        try {
            client.deleteTransaction(99)
            fail("Expected ApiException for HTTP 404")
        } catch (e: ApiException) {
            assertEquals(404, e.statusCode)
            assertFalse(e.isRetryable)
            assertEquals("Transaction not found", e.serverMessage)
        }

        try {
            client.deleteTransaction(0)
            fail("Expected IllegalArgumentException for non-positive id")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
