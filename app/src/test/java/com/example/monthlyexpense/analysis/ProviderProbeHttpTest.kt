package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.data.api.SnapshotReader
import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.provider.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.provider.spi.ModelTransportFactory
import com.example.monthlyexpense.analysis.security.ApiKeyVault
import com.example.monthlyexpense.analysis.security.CipherKeyProvider
import com.example.monthlyexpense.analysis.security.api.CredentialReader
import com.example.monthlyexpense.analysis.security.spi.*
import com.example.monthlyexpense.analysis.settings.api.ApiProtocol
import com.example.monthlyexpense.analysis.settings.api.ApiAuthScheme
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okhttp3.tls.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class) @Config(sdk = [35], application = android.app.Application::class)
class ProviderProbeHttpTest {
    @Test fun realTransportAndVault_probeAllProtocols_withoutLedgerOrSavedKeyChanges() = runBlocking {
        val certificate = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1").build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build()
        val server = MockWebServer()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
        server.start()
        // The fixture assembly owns both capabilities; only ModelProbe is handed to this flow.
        val snapshotReader = object : SnapshotReader {
            var calls = 0
            override suspend fun capture(grant: DataGrant, today: LocalDate, zoneId: ZoneId): AnalysisSnapshot {
                calls++; error("A capability probe must never read the ledger")
            }
        }
        val document = object : CredentialDocument {
            var bytes: ByteArray? = null
            override suspend fun readCredentials() = bytes?.copyOf()
            override suspend fun updateCredentials(transform: (ByteArray?) -> ByteArray) { bytes = transform(bytes?.copyOf()) }
        }
        val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val vault = ApiKeyVault(document, CipherKeyProvider { aes })
        var scopedReader: CredentialReader? = null
        val transports = object : ModelTransportFactory {
            override fun create(credentials: CredentialReader): ModelHttpTransport {
                scopedReader = credentials
                return ModelHttpTransport(credentials, client)
            }
        }
        val probe: ModelProbe = ProviderProbe(vault, transports)
        try {
            for (protocol in ApiProtocol.entries) for (consume in listOf(true, false)) {
                val profile = modelProfile(protocol, server.url("/v1").toString()).copy(
                    authScheme=if(protocol==ApiProtocol.ANTHROPIC_MESSAGES) ApiAuthScheme.X_API_KEY else ApiAuthScheme.BEARER)
                vault.put(profile.id, profile.origin, "saved-synthetic")
                val stored = document.bytes!!.copyOf()
                var count = 0
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        if(protocol==ApiProtocol.ANTHROPIC_MESSAGES) {
                            assertEquals("/v1/messages",request.path)
                            assertEquals("candidate-synthetic",request.getHeader("x-api-key"))
                            assertEquals("2023-06-01",request.getHeader("anthropic-version"))
                            assertNull(request.getHeader("Authorization"))
                        } else assertEquals("Bearer candidate-synthetic", request.getHeader("Authorization"))
                        val body = request.body.readUtf8()
                        assertFalse(body.contains("candidate-synthetic")); assertFalse(body.contains("saved-synthetic"))
                        val responseMode = protocol == ApiProtocol.RESPONSES
                        val items = JSONObject(body).getJSONArray(if (responseMode) "input" else "messages")
                        val last = items.getJSONObject(items.length() - 1)
                        val response = if (++count == 1) {
                            val challenge = Regex("[0-9a-f-]{36}").find(last.getString("content"))!!.value
                            val args = JSONObject.quote(JSONObject().put("value", challenge).toString())
                            if(protocol==ApiProtocol.ANTHROPIC_MESSAGES) """{"type":"message","role":"assistant","content":[{"type":"tool_use","id":"echo","name":"analysis_echo","input":{"value":"$challenge"}}],"stop_reason":"tool_use"}"""
                            else if (responseMode) """{"status":"completed","output":[{"type":"function_call","call_id":"echo","name":"analysis_echo","arguments":$args}]}"""
                            else """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"reasoning_content":"private synthetic reasoning","tool_calls":[{"id":"echo","type":"function","function":{"name":"analysis_echo","arguments":$args}}]}}]}"""
                        } else {
                            val result = if(protocol==ApiProtocol.ANTHROPIC_MESSAGES) last.getJSONArray("content").getJSONObject(0).getString("content")
                                else last.getString(if(responseMode) "output" else "content")
                            val receipt = JSONObject(result).getString("receipt")
                            val answer = if (consume) receipt else "I did not consume the receipt"
                            if(protocol==ApiProtocol.ANTHROPIC_MESSAGES) messagesText(answer) else if (responseMode) responsesText(answer) else chatText(answer)
                        }
                        return MockResponse().setBody(response)
                    }
                }
                assertEquals(if (consume) ProbeResult.Supported else ProbeResult.Unsupported, probe.test(profile, "candidate-synthetic"))
                assertEquals(2, count); assertArrayEquals(stored, document.bytes)
                assertEquals("saved-synthetic", vault.read(profile.id, profile.origin))
                assertNull(scopedReader!!.read(profile.id, profile.origin))
                assertEquals(0, snapshotReader.calls)
            }
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(401).setBody("private error")
            }
            val profile = modelProfile(root = server.url("/v1").toString())
            val stored = document.bytes!!.copyOf()
            assertEquals(ProbeResult.Failed(ModelErrorCode.AUTHENTICATION), probe.test(profile, "bad-synthetic"))
            assertArrayEquals(stored, document.bytes)
            assertEquals("saved-synthetic", vault.read(profile.id, profile.origin))
            assertNull(scopedReader!!.read(profile.id, profile.origin))
            assertEquals(0, snapshotReader.calls)
        } finally {
            server.shutdown(); client.connectionPool.evictAll(); client.dispatcher.executorService.shutdown()
        }
    }
}
