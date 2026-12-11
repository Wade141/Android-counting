package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.provider.DefaultCloudModelFactory
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.settings.api.ApiProtocol
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk = [35], application = android.app.Application::class)
class ProviderProtocolLimitsTest {
    @Test fun duplicateCallIdsAndOversizedArguments_areRejectedByAllProtocols() = runTest {
        for (protocol in ApiProtocol.entries) for (body in listOf(calls(protocol, listOf("a", "a")),
            calls(protocol, listOf("a"), "界".repeat(6000)), calls(protocol, (1..13).map { "$it" }))) {
            val session = DefaultCloudModelFactory(FakeModelTransport { body }).open(modelProfile(protocol), "fixed", listOf(echoTool))
            expect(ModelErrorCode.PROTOCOL) { session.generate(listOf(ModelInput.User("hello"))) }
            expect(ModelErrorCode.SESSION_CLOSED) { session.generate(listOf(ModelInput.User("hello"))) }
        }
    }
    @Test fun completeToolSetRequired_butOrderMayDiffer_andOutputSizeIsBounded() = runTest {
        for (protocol in ApiProtocol.entries) for (outputs in listOf(
            listOf(ModelInput.ToolOutput("a", "{}")),
            listOf(ModelInput.ToolOutput("a", "{}"), ModelInput.ToolOutput("a", "{}")),
            listOf(ModelInput.ToolOutput("a", "x".repeat(65537)), ModelInput.ToolOutput("b", "{}")),
            listOf(ModelInput.ToolOutput("b", "{}"), ModelInput.ToolOutput("a", "{}")))) {
            val transport = FakeModelTransport { calls(protocol, listOf("a", "b")) }
            val session = DefaultCloudModelFactory(transport).open(modelProfile(protocol), "fixed", listOf(echoTool))
            session.generate(listOf(ModelInput.User("hello")))
            transport.handler = { text(protocol) }
            when {
                outputs.first().callId == "b" -> assertEquals(ModelFinish.COMPLETE, session.generate(outputs).finish)
                outputs.first().contentJson.length > 65536 -> expect(ModelErrorCode.REQUEST_TOO_LARGE) { session.generate(outputs) }
                else -> expect(ModelErrorCode.PROTOCOL) { session.generate(outputs) }
            }
            assertEquals(if (outputs.first().callId == "b") 2 else 1, transport.bodies.size)
        }
    }
    @Test fun invalidUsageAndAccumulatedHistoryAreBounded() = runTest {
        for (protocol in ApiProtocol.entries) {
            for (count in listOf("-1", "1.5", "\"2\"", "9223372036854775808")) {
                val text = text(protocol)
                val body = text.dropLast(1) + ",\"usage\":{\"total_tokens\":$count}}"
                val session = DefaultCloudModelFactory(FakeModelTransport { body }).open(modelProfile(protocol), "fixed", listOf(echoTool))
                expect(ModelErrorCode.PROTOCOL) { session.generate(listOf(ModelInput.User("hi"))) }
            }
            val transport = FakeModelTransport { text(protocol,"x".repeat(262145)) }
            val session = DefaultCloudModelFactory(transport).open(modelProfile(protocol), "fixed", listOf(echoTool))
            assertEquals(ModelFinish.COMPLETE, session.generate(listOf(ModelInput.User("hi"))).finish)
            expect(ModelErrorCode.REQUEST_TOO_LARGE) { session.generate(listOf(ModelInput.User("next"))) }
            assertEquals(1, transport.bodies.size)
        }
    }
    private fun calls(protocol: ApiProtocol, ids: List<String>, arguments: String = "{}"): String {
        if (protocol == ApiProtocol.ANTHROPIC_MESSAGES) {
            val content = JSONArray()
            ids.forEach { content.put(JSONObject().put("type","tool_use").put("id",it).put("name","analysis_echo")
                .put("input",if(arguments=="{}") JSONObject() else JSONObject().put("value",arguments))) }
            return JSONObject().put("type","message").put("role","assistant").put("content",content).put("stop_reason","tool_use").toString()
        }
        val items = JSONArray()
        ids.forEachIndexed { index, id -> items.put(if (protocol == ApiProtocol.RESPONSES)
            JSONObject().put("id", "f$index").put("call_id", id).put("type", "function_call").put("name", "analysis_echo")
                .put("arguments", arguments).put("status", "completed")
            else JSONObject().put("id", id).put("type", "function").put("function", JSONObject().put("name", "analysis_echo").put("arguments", arguments))) }
        return if (protocol == ApiProtocol.RESPONSES) JSONObject().put("status", "completed").put("output", items).toString()
        else JSONObject().put("choices", JSONArray().put(JSONObject().put("finish_reason", "tool_calls").put("message",
            JSONObject().put("role", "assistant").put("content", JSONObject.NULL).put("tool_calls", items)))).toString()
    }
    private fun text(protocol:ApiProtocol,value:String="done") = when(protocol) {
        ApiProtocol.RESPONSES -> responsesText(value)
        ApiProtocol.CHAT_COMPLETIONS -> chatText(value)
        ApiProtocol.ANTHROPIC_MESSAGES -> messagesText(value)
    }
    private suspend fun expect(code: ModelErrorCode, action: suspend () -> Unit) {
        try { action(); fail("Expected $code") } catch (e: ModelFailure) { assertEquals(code, e.code); assertNull(e.cause) }
    }
}
