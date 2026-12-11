package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.provider.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.provider.spi.ModelTransport
import com.example.monthlyexpense.analysis.settings.api.*
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk = [35], application = android.app.Application::class)
internal class ChatCompletionsSessionTest : CloudModelSessionContract() {
    override fun open(transport: ModelTransport) = ChatCompletionsSession(
        modelProfile(ApiProtocol.CHAT_COMPLETIONS), "fixed rules", listOf(echoTool), transport)
    override fun response(text: String) = chatText(text)
    @Test fun multipleCallsEmptyContent_andReasoningAreReplayedById() = runTest {
        val transport = FakeModelTransport { """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"reasoning_content":"private-reasoning","tool_calls":[{"id":"a","type":"function","function":{"name":"analysis_echo","arguments":"{\"value\":\"one\"}"}},{"id":"b","type":"function","function":{"name":"analysis_echo","arguments":"{\"value\":\"two\"}"}}]}}],"usage":{"prompt_tokens":12,"completion_tokens":4,"total_tokens":16}}""" }
        val session = open(transport)
        val first = session.generate(listOf(ModelInput.User("synthetic test")))
        assertNull(first.text); assertEquals(listOf("a","b"), first.calls.map { it.callId })
        assertEquals(ModelFinish.TOOL_CALLS, first.finish); assertEquals(16L, first.usage!!.total)
        assertFalse(first.toString().contains("private-reasoning"))
        transport.handler = { chatText("done") }
        session.generate(listOf(ModelInput.ToolOutput("a", """{"value":"one"}"""), ModelInput.ToolOutput("b", """{"value":"two"}""")))
        val request = JSONObject(transport.bodies.last())
        val messages = request.getJSONArray("messages")
        assertEquals("private-reasoning", messages.getJSONObject(2).getString("reasoning_content"))
        assertEquals("a", messages.getJSONObject(3).getString("tool_call_id"))
        assertEquals("b", messages.getJSONObject(4).getString("tool_call_id"))
        assertEquals(4096, request.getInt("max_tokens"))
        for (field in listOf("temperature", "top_p", "tool_choice", "parallel_tool_calls", "store")) assertFalse(request.has(field))
        assertEquals("/chat/completions", transport.suffixes.last())
    }
    @Test fun textPlusCallsNeverHidesTools_andWrongOutputPairCloses() = runTest {
        val transport = FakeModelTransport { """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":"checking","tool_calls":[{"id":"a","type":"function","function":{"name":"analysis_echo","arguments":"{}"}}]}}]}""" }
        val session = open(transport)
        val turn = session.generate(listOf(ModelInput.User("hello")))
        assertEquals("checking", turn.text); assertEquals(ModelFinish.TOOL_CALLS, turn.finish)
        try { session.generate(listOf(ModelInput.ToolOutput("wrong", "{}"))); fail() }
        catch (e: ModelFailure) { assertEquals(ModelErrorCode.PROTOCOL, e.code) }
        assertEquals(1, transport.bodies.size)
    }
    @Test fun terminalReasoningIsPreservedAcrossTheNextUserTurn_andTruncationIsExplicit() = runTest {
        val transport = FakeModelTransport { """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"done","reasoning_content":"private-terminal"}}]}""" }
        val session = open(transport)
        session.generate(listOf(ModelInput.User("first")))
        transport.handler = { """{"choices":[{"finish_reason":"length","message":{"role":"assistant","content":"partial"}}]}""" }
        assertEquals(ModelFinish.TRUNCATED, session.generate(listOf(ModelInput.User("second"))).finish)
        assertEquals("private-terminal", JSONObject(transport.bodies.last()).getJSONArray("messages").getJSONObject(2).getString("reasoning_content"))
        try { session.generate(listOf(ModelInput.User("third"))); fail() } catch (e: ModelFailure) { assertEquals(ModelErrorCode.SESSION_CLOSED,e.code) }
    }
}
