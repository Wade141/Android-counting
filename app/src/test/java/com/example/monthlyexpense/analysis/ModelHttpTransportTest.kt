package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.provider.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.security.api.CredentialReader
import com.example.monthlyexpense.analysis.settings.api.*
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.mockwebserver.*
import okhttp3.tls.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class) @Config(sdk = [35], application = android.app.Application::class)
class ModelHttpTransportTest {
    @Test fun mismatchedPathsAndInvalidKeysCannotSendRequests() = runBlocking {
        val policy=DefaultProtocolWirePolicy()
        for(protocol in com.example.monthlyexpense.analysis.settings.api.ApiProtocol.entries) {
            val p=profile.copy(protocol=protocol)
            for(path in listOf("/messages","/responses","/chat/completions","//evil.test","/messages?x=1")) {
                if(path!=policy.resolve(protocol,p.authScheme).suffix)
                    expect(ModelErrorCode.PROTOCOL) { transport().post(p,path,"{}") }
            }
        }
        assertEquals(0,reads.get()); assertEquals(0,server.requestCount)
        val invalid=ModelHttpTransport(object:CredentialReader {
            override suspend fun read(profileId:String,origin:String)="bad\r\nheader"
        },client)
        val p=profile.copy(protocol=com.example.monthlyexpense.analysis.settings.api.ApiProtocol.ANTHROPIC_MESSAGES,
            authScheme=com.example.monthlyexpense.analysis.settings.api.ApiAuthScheme.X_API_KEY)
        expect(ModelErrorCode.AUTHENTICATION) { invalid.post(p,"/messages","{}") }
        assertEquals(0,server.requestCount)
    }
    @Test fun messagesErrorsRedirectTimeoutAndCancellationKeepExistingSafetyPolicy() = runBlocking {
        for(auth in com.example.monthlyexpense.analysis.settings.api.ApiAuthScheme.entries) {
            val p=profile.copy(protocol=com.example.monthlyexpense.analysis.settings.api.ApiProtocol.ANTHROPIC_MESSAGES,authScheme=auth)
            for((status,code) in listOf(401 to ModelErrorCode.AUTHENTICATION,429 to ModelErrorCode.RATE_LIMIT,503 to ModelErrorCode.SERVER_ERROR)) {
                val before=server.requestCount
                server.enqueue(MockResponse().setResponseCode(status).setHeader("Retry-After","0").setBody("synthetic-secret private"))
                expect(code) { transport().post(p,"/messages","{}") }
                assertEquals(before+1,server.requestCount)
                server.takeRequest(2,TimeUnit.SECONDS)
            }
            val other=MockWebServer().apply { start() }
            try {
                server.enqueue(MockResponse().setResponseCode(307).setHeader("Location",other.url("/leak")))
                expect(ModelErrorCode.PROTOCOL) { transport().post(p,"/messages","{}") }
                assertEquals(0,other.requestCount); server.takeRequest(2,TimeUnit.SECONDS)
            } finally { other.shutdown() }
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            expect(ModelErrorCode.TIMEOUT) { transport(150).post(p,"/messages","{}") }
            server.takeRequest(2,TimeUnit.SECONDS)
            val before=cancellations.get()
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val job=async(Dispatchers.Default) { transport().post(p,"/messages","{}") }
            assertNotNull(withContext(Dispatchers.IO) { server.takeRequest(5,TimeUnit.SECONDS) })
            job.cancelAndJoin(); assertEquals(before+1,cancellations.get())
        }
    }
    @Test fun messagesUsesExactlyTheSelectedAuthenticationAndVersion() = runBlocking {
        for(auth in com.example.monthlyexpense.analysis.settings.api.ApiAuthScheme.entries) {
            val p=profile.copy(protocol=com.example.monthlyexpense.analysis.settings.api.ApiProtocol.ANTHROPIC_MESSAGES,authScheme=auth)
            server.enqueue(MockResponse().setBody("{}"))
            transport().post(p,"/messages","{}")
            val request=server.takeRequest(2,TimeUnit.SECONDS)!!
            assertEquals("/v1/messages",request.path)
            assertEquals("2023-06-01",request.getHeader("anthropic-version"))
            val bearer=auth==com.example.monthlyexpense.analysis.settings.api.ApiAuthScheme.BEARER
            assertEquals(if(bearer) "Bearer synthetic-secret" else null,request.getHeader("Authorization"))
            assertEquals(if(bearer) null else "synthetic-secret",request.getHeader("x-api-key"))
            assertFalse(request.body.readUtf8().contains("synthetic-secret"))
        }
    }
    private val server = MockWebServer()
    private val cert = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost")
        .addSubjectAlternativeName("127.0.0.1").build()
    private val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
    private val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build()
    private val reads = AtomicInteger()
    private val cancellations = AtomicInteger()
    private val reader = object : CredentialReader {
        override suspend fun read(profileId: String, origin: String): String {
            reads.incrementAndGet()
            assertEquals(profile.origin, origin)
            return "synthetic-secret"
        }
    }
    private val profile get() = modelProfile(root = server.url("/v1").toString())
    @Before fun start() {
        val tls = HandshakeCertificates.Builder().heldCertificate(cert).build()
        server.useHttps(tls.sslSocketFactory(), false); server.start()
    }
    @After fun stop() { server.shutdown(); client.connectionPool.evictAll(); client.dispatcher.executorService.shutdown() }
    private fun transport(timeoutMillis: Long = 60_000): ModelHttpTransport =
        ModelHttpTransport(reader, client.newBuilder().eventListener(object : EventListener() {
            override fun canceled(call: Call) { cancellations.incrementAndGet() }
        }).build(), ModelHttpTimeouts(callMillis = timeoutMillis))
    @Test fun keyOnlyAppearsInAuthorization_atExpectedOriginAndPath() = runBlocking {
        server.enqueue(MockResponse().setBody("{}"))
        assertEquals("{}", transport().post(profile, "/responses", """{"model":"synthetic"}"""))
        val request = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("/v1/responses", request.path)
        assertEquals("Bearer synthetic-secret", request.getHeader("Authorization"))
        assertFalse(request.body.readUtf8().contains("synthetic-secret"))
        assertEquals(1, server.requestCount)
    }
    @Test fun invalidDestinationAndTooLargeRequestFailBeforeCredentialRead() = runBlocking {
        val transport = transport()
        for (root in listOf("http://localhost", "https://u:p@example.com", "https://example.com?q=x",
            "https://example.com#x", "https://example.com/v1/responses", "https://example.com/v1/%2e%2e")) {
            expect(ModelErrorCode.PROTOCOL) { transport.post(modelProfile(root = root), "/responses", "{}") }
        }
        expect(ModelErrorCode.PROTOCOL) { transport.post(profile, "https://other.invalid", "{}") }
        expect(ModelErrorCode.REQUEST_TOO_LARGE) { transport.post(profile, "/responses", "界".repeat(90_000)) }
        assertEquals(0, reads.get()); assertEquals(0, server.requestCount)
    }
    @Test fun httpFailuresAreClassifiedAndSanitized_withoutRetry() = runBlocking {
        for ((status, code) in listOf(401 to ModelErrorCode.AUTHENTICATION, 403 to ModelErrorCode.AUTHENTICATION,
            429 to ModelErrorCode.RATE_LIMIT, 500 to ModelErrorCode.SERVER_ERROR, 503 to ModelErrorCode.SERVER_ERROR,
            408 to ModelErrorCode.TIMEOUT, 413 to ModelErrorCode.REQUEST_TOO_LARGE)) {
            val previous = server.requestCount
            server.enqueue(MockResponse().setResponseCode(status).setHeader("Retry-After","0").setBody("""{"error":{"message":"private-response","code":"private-code"}}"""))
            expect(code) { transport().post(profile, "/responses", "{}") }
            assertEquals(previous + 1, server.requestCount)
        }
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"code":"context_length_exceeded","message":"private"}}"""))
        expect(ModelErrorCode.CONTEXT_LIMIT) { transport().post(profile, "/responses", "{}") }
    }
    @Test fun redirectsAreNotFollowed_andRateLimitRetainsOnlyNumericRetryAfter() = runBlocking {
        val destination = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", destination.url("/leak")))
            expect(ModelErrorCode.PROTOCOL) { transport().post(profile, "/responses", "{}") }
            assertEquals(0, destination.requestCount)
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After","7").setBody("private"))
            try { transport().post(profile, "/responses", "{}"); fail() }
            catch (e: ModelFailure) { assertEquals(7L,e.retryAfterSeconds); assertEquals(ModelErrorCode.RATE_LIMIT,e.code) }
        } finally { destination.shutdown() }
    }
    @Test fun contentLengthAndChunkedBodiesAreBounded() = runBlocking {
        for (response in listOf(MockResponse().setBody("x".repeat(1_048_577)),
            MockResponse().setChunkedBody("x".repeat(1_048_577), 8192))) {
            server.enqueue(response)
            expect(ModelErrorCode.RESPONSE_TOO_LARGE) { transport().post(profile,"/responses","{}") }
        }
    }
    @Test fun decompressedBodyIsBounded_andDefaultTrustRejectsTestCertificate() = runBlocking {
        val compressed = okio.Buffer()
        okio.GzipSink(compressed).use { gzip ->
            val source = okio.Buffer().writeUtf8("x".repeat(1_048_577))
            gzip.write(source, source.size)
        }
        server.enqueue(MockResponse().setHeader("Content-Encoding", "gzip").setBody(compressed))
        expect(ModelErrorCode.RESPONSE_TOO_LARGE) { transport().post(profile, "/responses", "{}") }
        expect(ModelErrorCode.NETWORK) { ModelHttpTransport(reader).post(profile, "/responses", "{}") }
        assertEquals(1, server.requestCount)
    }
    @Test fun disconnectDoesNotRetryPost_andTimeoutIsTyped() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        expect(ModelErrorCode.NETWORK) { transport().post(profile,"/responses","{}") }
        assertEquals(1, server.requestCount)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        expect(ModelErrorCode.TIMEOUT) { transport(150).post(profile,"/responses","{}") }
        assertEquals(2, server.requestCount)
    }
    @Test fun cancellationCancelsUnderlyingCall() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val job = async(Dispatchers.Default) { transport().post(profile,"/responses","{}") }
        assertNotNull(withContext(Dispatchers.IO) { server.takeRequest(5,TimeUnit.SECONDS) })
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(1,cancellations.get())
    }
    private suspend fun expect(code: ModelErrorCode, action: suspend () -> Unit) {
        try { action(); fail("Expected $code") } catch (e: ModelFailure) {
            assertEquals(code,e.code); assertNull(e.cause)
            assertFalse(e.toString().contains("synthetic-secret")); assertFalse(e.toString().contains("private"))
        }
    }
}
