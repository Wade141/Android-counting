package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.provider.spi.ModelTransport
import com.example.monthlyexpense.analysis.settings.api.ModelProfile
import com.example.monthlyexpense.analysis.tools.api.ToolDefinition
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** Lifecycle and pairing only; protocol serialization and network IO are separate collaborators. */
internal class ProtocolSession(
    private val profile: ModelProfile, private val prompt: String, tools: List<ToolDefinition>,
    private val transport: ModelTransport, private val codec: ProtocolCodec
) : CloudModelSession {
    private val definitions = tools.toList()
    private val serial = Mutex()
    private val monitor = Any()
    private var closed = false
    private var active: Job? = null
    private var history = emptyList<JSONObject>()
    private var pending = emptySet<String>()

    override suspend fun generate(inputs: List<ModelInput>): ModelTurn = serial.withLock {
        coroutineScope {
            val job = currentCoroutineContext().job
            val previous = synchronized(monitor) {
                if (closed) throw ModelFailure(ModelErrorCode.SESSION_CLOSED)
                active = job
                history to pending
            }
            try {
                val supplied = inputs.toList()
                validateInputs(supplied, previous.second)
                val staged = previous.first + codec.inputItems(supplied)
                val request = codec.request(profile, prompt, definitions, staged)
                if (request.toByteArray(Charsets.UTF_8).size > 262144) throw ModelFailure(ModelErrorCode.REQUEST_TOO_LARGE)
                val result = codec.decode(transport.post(profile, codec.suffix, request))
                currentCoroutineContext().ensureActive()
                val ids = result.turn.calls.map { it.callId }
                if (ids.any { it.isBlank() || it.length > 256 } || ids.distinct().size != ids.size || ids.size > 12)
                    throw ModelFailure(ModelErrorCode.PROTOCOL)
                synchronized(monitor) {
                    if (closed) throw ModelFailure(ModelErrorCode.SESSION_CLOSED)
                    if (result.turn.finish in setOf(ModelFinish.TRUNCATED, ModelFinish.REFUSED)) terminate()
                    else { history = staged + result.replay; pending = ids.toSet() }
                }
                result.turn
            } catch (e: CancellationException) { synchronized(monitor) { terminate() }; throw e }
            catch (e: ModelFailure) { synchronized(monitor) { terminate() }; throw e }
            catch (_: Exception) { synchronized(monitor) { terminate() }; throw ModelFailure(ModelErrorCode.PROTOCOL) }
            finally { synchronized(monitor) { active = null } }
        }
    }
    override fun close() {
        val running = synchronized(monitor) { val job = active; terminate(); job }
        running?.cancel()
    }
    private fun terminate() { closed = true; history = emptyList(); pending = emptySet() }
    private fun validateInputs(inputs: List<ModelInput>, expected: Set<String>) {
        if (inputs.isEmpty() || inputs.size > 12) ProviderJson.invalid()
        if (expected.isEmpty()) {
            val user = inputs.singleOrNull() as? ModelInput.User ?: ProviderJson.invalid()
            if (user.text.isBlank()) ProviderJson.invalid()
            if (user.text.codePointCount(0, user.text.length) > 4000) throw ModelFailure(ModelErrorCode.REQUEST_TOO_LARGE)
        } else {
            val outputs = inputs.map { it as? ModelInput.ToolOutput ?: ProviderJson.invalid() }
            if (outputs.map { it.callId }.toSet() != expected || outputs.size != expected.size) ProviderJson.invalid()
            if (outputs.any { it.contentJson.toByteArray(Charsets.UTF_8).size > 65536 })
                throw ModelFailure(ModelErrorCode.REQUEST_TOO_LARGE)
        }
    }
}
