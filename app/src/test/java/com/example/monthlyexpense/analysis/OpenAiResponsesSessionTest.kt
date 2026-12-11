package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.provider.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.provider.spi.ModelTransport
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk = [35], application = android.app.Application::class)
internal class OpenAiResponsesSessionTest : CloudModelSessionContract() {
    override fun open(transport: ModelTransport) = OpenAiResponsesSession(modelProfile(), "fixed rules", listOf(echoTool), transport)
    override fun response(text: String) = responsesText(text)
    @Test fun optionalFunctionItemIdAndStatus_doNotPreventCallIdRoundTrip() = runTest {
        val transport = FakeModelTransport { """{"status":"completed","output":[{"type":"function_call","call_id":"c","name":"analysis_echo","arguments":"{}"}]}""" }
        val session = open(transport)
        assertEquals("c", session.generate(listOf(ModelInput.User("hello"))).calls.single().callId)
        transport.handler = { responsesText() }
        session.generate(listOf(ModelInput.ToolOutput("c", "{}")))
        val replay = JSONObject(transport.bodies.last()).getJSONArray("input").getJSONObject(1)
        assertFalse(replay.has("id")); assertFalse(replay.has("status"))
        assertEquals("c", replay.getString("call_id"))
    }
    @Test fun orderedReplayPreservesReasoningPhaseAndCalls_withoutResponseEnvelope() = runTest {
        val transport = FakeModelTransport { """{"id":"resp-private","status":"completed","created_at":1,"output":[{"type":"reasoning","id":"rs1","summary":[{"type":"summary_text","text":"private summary"}],"encrypted_content":"encrypted-state"},{"type":"message","id":"msg1","status":"completed","role":"assistant","phase":"commentary","content":[{"type":"output_text","text":"checking","annotations":[]}]},{"type":"function_call","id":"fc1","call_id":"call1","name":"analysis_echo","arguments":"{}","status":"completed"}]}""" }
        val session = open(transport)
        val turn = session.generate(listOf(ModelInput.User("hello")))
        assertEquals(ModelFinish.TOOL_CALLS, turn.finish); assertEquals("checking", turn.text)
        assertFalse(turn.toString().contains("private summary")); assertFalse(turn.toString().contains("encrypted-state"))
        transport.handler = { responsesText() }
        session.generate(listOf(ModelInput.ToolOutput("call1", """{"value":"synthetic"}""")))
        val request = JSONObject(transport.bodies.last())
        assertFalse(request.getBoolean("store"))
        assertEquals(4096, request.getInt("max_output_tokens"))
        assertEquals("reasoning.encrypted_content", request.getJSONArray("include").getString(0))
        assertFalse(request.has("previous_response_id")); assertFalse(request.has("created_at"))
        val items = request.getJSONArray("input")
        assertEquals("encrypted-state", items.getJSONObject(1).getString("encrypted_content"))
        assertEquals("commentary", items.getJSONObject(2).getString("phase"))
        assertEquals("function_call", items.getJSONObject(3).getString("type"))
        assertEquals("call1", items.getJSONObject(4).getString("call_id"))
        assertEquals("function_call_output", items.getJSONObject(4).getString("type"))
        assertFalse(request.getJSONArray("tools").getJSONObject(0).getBoolean("strict"))
        assertEquals("/responses", transport.suffixes.last())
    }
    @Test fun unknownOutputCannotBeReportedComplete_andRefusalOrIncompleteIsExplicit() = runTest {
        for (body in listOf(
            """{"status":"completed","output":[{"type":"unknown_new_type"}]}""",
            """{"status":"completed","output":[]}""",
            """{"status":"queued","output":[]}""")) {
            try { open(FakeModelTransport { body }).generate(listOf(ModelInput.User("hi"))); fail() }
            catch (e: ModelFailure) { assertEquals(ModelErrorCode.PROTOCOL, e.code) }
        }
        val incomplete = """{"status":"incomplete","incomplete_details":{"reason":"max_output_tokens"},"output":[]}"""
        assertEquals(ModelFinish.TRUNCATED, open(FakeModelTransport { incomplete }).generate(listOf(ModelInput.User("hi"))).finish)
        val refusal = """{"status":"completed","output":[{"type":"message","role":"assistant","id":"m","status":"completed","content":[{"type":"refusal","refusal":"cannot"}]}]}"""
        assertEquals(ModelFinish.REFUSED, open(FakeModelTransport { refusal }).generate(listOf(ModelInput.User("hi"))).finish)
    }
}
