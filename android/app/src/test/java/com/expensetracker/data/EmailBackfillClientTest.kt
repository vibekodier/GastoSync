package com.expensetracker.data

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class EmailBackfillClientTest {
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val lastMethod = AtomicReference<String>()
    private val lastBody = AtomicReference<String>()
    private val lastAuthHeader = AtomicReference<String>()
    private val stealHits = AtomicInteger(0)

    @Volatile
    private var nextStatus: Int = 200

    @Volatile
    private var nextBody: String = "{}"

    @Volatile
    private var nextLocation: String? = null

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            handle(exchange)
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}/exec"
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
        lastAuthHeader.set(exchange.requestHeaders.getFirst("x-api-key") ?: exchange.requestHeaders.getFirst("Authorization"))
        lastBody.set(exchange.requestBody.readBytes().toString(Charsets.UTF_8))

        val bytes = nextBody.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        nextLocation?.let { exchange.responseHeaders.add("Location", it) }
        exchange.sendResponseHeaders(nextStatus, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    @Test
    fun enforcesHttpsExceptLocalhostAndRejectsBlankSecret() {
        assertEquals("https", EmailBackfillClient.validateEndpointUrl("https://script.google.com/macros/s/abc/exec").scheme)
        assertEquals("http", EmailBackfillClient.validateEndpointUrl("http://localhost:8080/exec").scheme)
        assertEquals("http", EmailBackfillClient.validateEndpointUrl("http://127.0.0.1:8080/exec").scheme)

        val rejected = listOf(
            "http://script.google.com/macros/s/abc/exec",
            "http://example.com/exec",
            "ftp://example.com/exec",
            "not-a-url",
            "",
        )
        for (url in rejected) {
            try {
                EmailBackfillClient(url, "secret")
                fail("Expected IllegalArgumentException for $url")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }

        try {
            EmailBackfillClient(baseUrl, "   ")
            fail("Expected IllegalArgumentException for blank secret")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun validatesDateRangeMax31DaysBeforeCallingServer() {
        val client = EmailBackfillClient(baseUrl, "test-secret")
        nextStatus = 500

        try {
            client.backfill(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1))
            fail("Expected IllegalArgumentException for 32-day range")
        } catch (_: IllegalArgumentException) {
            assertNull(lastMethod.get())
        }

        try {
            client.backfill(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 9))
            fail("Expected IllegalArgumentException for inverted range")
        } catch (_: IllegalArgumentException) {
            assertNull(lastMethod.get())
        }
    }

    @Test
    fun postsSecretAndIsoDatesAndFollowsSingleGoogleusercontentHttpsGetRedirect() {
        nextStatus = 302
        nextLocation = "https://script.googleusercontent.com/macros/echo?user_content_key=abc&lib=xyz"
        nextBody = ""

        val capturedRedirect = AtomicReference<Request>()
        val interceptClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.host == EmailBackfillClient.ALLOWED_REDIRECT_HOST) {
                    capturedRedirect.set(req)
                    val json = """
                        {
                          "ok": true,
                          "totalMatched": 5,
                          "added": 2,
                          "matched": 1,
                          "alreadySaved": 1,
                          "skippedOrFailed": 1,
                          "lastError": "Skipped oversized email"
                        }
                    """.trimIndent()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(json.toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    chain.proceed(req)
                }
            }
            .build()

        val client = EmailBackfillClient(baseUrl, "my-backfill-secret", interceptClient)
        val res = client.backfill(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))

        assertEquals("POST", lastMethod.get())
        assertNull(lastAuthHeader.get())
        val sentJson = JSONObject(lastBody.get())
        assertEquals("my-backfill-secret", sentJson.getString("secret"))
        assertEquals("2026-12-01", sentJson.getString("startDate"))
        assertEquals("2026-12-31", sentJson.getString("endDate"))

        val redirectReq = capturedRedirect.get()
        assertEquals("GET", redirectReq.method)
        assertEquals("https", redirectReq.url.scheme)
        assertEquals("script.googleusercontent.com", redirectReq.url.host)
        assertNull(redirectReq.body)
        assertNull(redirectReq.header("Authorization"))
        assertNull(redirectReq.header("x-api-key"))
        assertEquals(setOf("Accept"), redirectReq.headers.names())

        assertTrue(res.ok)
        assertEquals(5, res.totalMatched)
        assertEquals(2, res.added)
        assertEquals(1, res.matched)
        assertEquals(1, res.alreadySaved)
        assertEquals(1, res.skippedOrFailed)
        assertEquals("Skipped oversized email", res.lastError)
        assertEquals(res.added, res.toScanSummary().added)
    }

    @Test
    fun rejectsDisallowedRedirectHostsSchemesPortsAndChainedRedirects() {
        val disallowed = listOf(
            null,
            "",
            "/relative/path",
            "http://script.googleusercontent.com/macros/echo",
            "https://script.googleusercontent.com:8443/macros/echo",
            "https://evil.example/macros/echo",
            "https://script.googleusercontent.com.evil.example/macros/echo",
            "https://evil-script.googleusercontent.com/macros/echo",
            "https://user:pass@script.googleusercontent.com/macros/echo",
        )
        for (location in disallowed) {
            try {
                EmailBackfillClient.validateRedirectUrl(location)
                fail("Expected ApiException for disallowed redirect: $location")
            } catch (e: ApiException) {
                assertEquals(302, e.statusCode)
                assertFalse(e.isRetryable)
            }
        }

        // End-to-end: server redirects to local /steal path; client must never hit it.
        nextStatus = 302
        nextLocation = "http://127.0.0.1:${server.address.port}/steal"
        nextBody = ""
        stealHits.set(0)

        val client = EmailBackfillClient(baseUrl, "secret")
        try {
            client.backfill(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7))
            fail("Expected ApiException for redirect to localhost")
        } catch (e: ApiException) {
            assertEquals(302, e.statusCode)
            assertFalse(e.isRetryable)
            assertEquals(0, stealHits.get())
        }

        // Chained 302 on the googleusercontent GET must not be followed.
        nextLocation = "https://script.googleusercontent.com/macros/echo?step=1"
        val hops = AtomicInteger(0)
        val chainedClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.host == EmailBackfillClient.ALLOWED_REDIRECT_HOST) {
                    hops.incrementAndGet()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "https://script.googleusercontent.com/macros/echo?step=2")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    chain.proceed(req)
                }
            }
            .build()

        try {
            EmailBackfillClient(baseUrl, "secret", chainedClient)
                .backfill(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7))
            fail("Expected ApiException for chained redirect")
        } catch (e: ApiException) {
            assertEquals(302, e.statusCode)
            assertEquals(1, hops.get())
        }
    }

    @Test
    fun parsesErrorJsonAndMapsHttpErrorsAndInvalidJson() {
        val client = EmailBackfillClient(baseUrl, "secret")

        nextStatus = 200
        nextLocation = null
        nextBody = """{"ok":false,"error":"Unauthorized"}"""
        val unauthorized = client.backfill(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1))
        assertFalse(unauthorized.ok)
        assertEquals("Unauthorized", unauthorized.error)

        nextStatus = 503
        nextBody = """{"error":"temporarily unavailable"}"""
        try {
            client.backfill(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1))
            fail("Expected ApiException for HTTP 503")
        } catch (e: ApiException) {
            assertEquals(503, e.statusCode)
            assertTrue(e.isRetryable)
            assertEquals("temporarily unavailable", e.serverMessage)
        }

        nextStatus = 404
        nextBody = "<html>not found</html>"
        try {
            client.backfill(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1))
            fail("Expected ApiException for HTTP 404")
        } catch (e: ApiException) {
            assertEquals(404, e.statusCode)
            assertFalse(e.isRetryable)
        }

        nextStatus = 200
        nextBody = "<html>login required</html>"
        try {
            client.backfill(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1))
            fail("Expected ApiException for non-JSON 200")
        } catch (e: ApiException) {
            assertEquals(200, e.statusCode)
            assertFalse(e.isRetryable)
        }
    }
}
