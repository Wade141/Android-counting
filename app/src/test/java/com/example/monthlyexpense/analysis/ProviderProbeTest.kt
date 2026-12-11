package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.provider.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.provider.spi.*
import com.example.monthlyexpense.analysis.security.api.CredentialReader
import com.example.monthlyexpense.analysis.settings.api.*
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk = [35], application = android.app.Application::class)
class ProviderProbeTest {
    private val saved = object : CredentialReader {
        override suspend fun read(profileId: String, origin: String) = "saved-secret"
    }
    @Test fun supportedRequiresEchoCallAndConsumption_forBothProtocols() = runTest {
        for (protocol in listOf(ApiProtocol.RESPONSES, ApiProtocol.CHAT_COMPLETIONS)) {
            var calls = 0
            val factory = object : ModelTransportFactory {
                override fun create(credentials: CredentialReader) = FakeModelTransport { body ->
                    assertEquals("saved-secret", credentials.read("profile","https://example.test"))
                    calls++
                    val json = JSONObject(body)
                    val messages = json.getJSONArray(if(protocol == ApiProtocol.RESPONSES) "input" else "messages")
                    if (calls == 1) {
                        val user = messages.getJSONObject(messages.length()-1).getString("content")
                        val value = Regex("[0-9a-f-]{36}").find(user)!!.value
                        val args = JSONObject().put("value",value).toString()
                        if (protocol == ApiProtocol.RESPONSES)
                            """{"status":"completed","output":[{"id":"fc1","type":"function_call","call_id":"c","name":"analysis_echo","arguments":${JSONObject.quote(args)},"status":"completed"}]}"""
                        else """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"tool_calls":[{"id":"c","type":"function","function":{"name":"analysis_echo","arguments":${JSONObject.quote(args)}}}]}}]}"""
                    } else {
                        val output = messages.getJSONObject(messages.length()-1).getString(if(protocol == ApiProtocol.RESPONSES) "output" else "content")
                        val receipt = JSONObject(output).getString("receipt")
                        if(protocol == ApiProtocol.RESPONSES) responsesText(receipt) else chatText(receipt)
                    }
                }
            }
            assertEquals(ProbeResult.Supported, ProviderProbe(saved,factory).test(modelProfile(protocol)))
            assertEquals(2,calls)
        }
    }
    @Test fun modelsListOrPlainAnswer_isNotToolSupport() = runTest {
        for (response in listOf("""{"object":"list","data":[]}""",responsesText("I support tools"))) {
            val factory = object : ModelTransportFactory {
                override fun create(credentials: CredentialReader) = FakeModelTransport { response }
            }
            assertEquals(ProbeResult.Unsupported,ProviderProbe(saved,factory).test(modelProfile()))
        }
    }
    @Test fun candidateKeyIsPrivateAndNotSaved_whenAuthenticationFails() = runTest {
        var observed: String? = null
        val factory = object : ModelTransportFactory {
            override fun create(credentials: CredentialReader) = FakeModelTransport {
                observed = credentials.read("profile","https://example.test")
                throw ModelFailure(ModelErrorCode.AUTHENTICATION)
            }
        }
        val before = modelProfile()
        assertEquals(ProbeResult.Failed(ModelErrorCode.AUTHENTICATION),ProviderProbe(saved,factory).test(before,"candidate-secret"))
        assertEquals("candidate-secret",observed)
        assertEquals("saved-secret",saved.read(before.id,before.origin))
        assertEquals(modelProfile(),before)
    }
    @Test fun networkFailureIsFailed_andCancellationPropagates() = runTest {
        for (code in listOf(ModelErrorCode.NETWORK,ModelErrorCode.TIMEOUT,ModelErrorCode.RATE_LIMIT)) {
            val factory = object : ModelTransportFactory {
                override fun create(credentials: CredentialReader) = FakeModelTransport { throw ModelFailure(code) }
            }
            assertEquals(ProbeResult.Failed(code),ProviderProbe(saved,factory).test(modelProfile()))
        }
        val cancelled = object : ModelTransportFactory {
            override fun create(credentials: CredentialReader) = FakeModelTransport { throw kotlinx.coroutines.CancellationException() }
        }
        try { ProviderProbe(saved,cancelled).test(modelProfile()); fail() } catch (_: kotlinx.coroutines.CancellationException) { }
    }
}
