package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.provider.spi.ModelTransportFactory
import com.example.monthlyexpense.analysis.security.api.*
import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.tools.api.ToolDefinition
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.UUID

internal class ProviderProbe(
    private val credentials: CredentialReader, private val transports: ModelTransportFactory,
    private val policy: com.example.monthlyexpense.analysis.provider.spi.ProtocolWirePolicy = DefaultProtocolWirePolicy()
) : ModelProbe {
    override suspend fun test(profile: ModelProfile, candidateKey: String?): ProbeResult {
        var temporary: CandidateCredentialReader? = null
        var session: CloudModelSession? = null
        try {
            val suffix = policy.resolve(profile.protocol,profile.authScheme).suffix
            val endpoint = ProviderEndpoint.resolve(profile, suffix,policy)
            if (candidateKey != null) {
                if (!CredentialKeyValidation.isValid(candidateKey)) return ProbeResult.Failed(ModelErrorCode.AUTHENTICATION)
                temporary = CandidateCredentialReader(profile.id, endpoint.origin, candidateKey)
            }
            val transport = transports.create(temporary ?: credentials)
            session = DefaultCloudModelFactory(transport).open(profile,
                "This is a synthetic tool capability test. Call analysis_echo with the requested value. After the tool output, reply with only its receipt.",
                listOf(ECHO))
            val value = UUID.randomUUID().toString()
            val first = session.generate(listOf(ModelInput.User("Call analysis_echo with value $value.")))
            if (first.finish != ModelFinish.TOOL_CALLS || first.calls.size != 1) return ProbeResult.Unsupported
            val call = first.calls.single()
            if (call.name != ECHO.name) return ProbeResult.Unsupported
            val args = ProviderJson.parse(call.argumentsJson)
            if (args.length() != 1 || ProviderJson.string(args, "value") != value) return ProbeResult.Unsupported
            // Generated only AFTER the tool call: an answer cannot claim support by guessing the initial request.
            val receipt = UUID.randomUUID().toString()
            val output = JSONObject().put("value", value).put("receipt", receipt).toString()
            val second = session.generate(listOf(ModelInput.ToolOutput(call.callId, output)))
            return if (second.finish == ModelFinish.COMPLETE && second.calls.isEmpty() && second.text?.trim() == receipt)
                ProbeResult.Supported else ProbeResult.Unsupported
        } catch (e: CancellationException) { throw e }
        catch (e: ModelFailure) {
            return if (e.code == ModelErrorCode.PROTOCOL) ProbeResult.Unsupported else ProbeResult.Failed(e.code)
        } catch (_: Exception) { return ProbeResult.Failed(ModelErrorCode.PROTOCOL) }
        finally { session?.close(); temporary?.clear() }
    }
    companion object {
        private val ECHO = ToolDefinition("analysis_echo", "Return a synthetic value and a receipt; no ledger access.",
            """{"type":"object","properties":{"value":{"type":"string"}},"required":["value"],"additionalProperties":false}""")
    }
}
