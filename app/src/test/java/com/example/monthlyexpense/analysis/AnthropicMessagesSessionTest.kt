package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.provider.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.provider.spi.ModelTransport
import com.example.monthlyexpense.analysis.settings.api.ApiProtocol
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
internal class AnthropicMessagesSessionTest:CloudModelSessionContract() {
    override fun open(transport:ModelTransport)=DefaultCloudModelFactory(transport).open(
        modelProfile(ApiProtocol.ANTHROPIC_MESSAGES),"fixed rules",listOf(echoTool))
    override fun response(text:String)=messagesText(text)
    @Test fun parallelToolsAreReplayedThenAnsweredInOneUserMessage() = runTest {
        val transport=FakeModelTransport { messagesCalls() }
        val session=open(transport)
        val turn=session.generate(listOf(ModelInput.User("check")))
        assertEquals(listOf("a","b"),turn.calls.map { it.callId })
        val first=JSONObject(transport.bodies.single())
        assertEquals("fixed rules",first.getString("system"))
        assertEquals(4096,first.getInt("max_tokens")); assertFalse(first.getBoolean("stream"))
        assertTrue(first.getJSONArray("tools").getJSONObject(0).has("input_schema"))
        transport.handler={ response("done") }
        assertEquals(ModelFinish.COMPLETE,session.generate(listOf(ModelInput.ToolOutput("b","{}",true),ModelInput.ToolOutput("a","{}"))).finish)
        val messages=JSONObject(transport.bodies.last()).getJSONArray("messages")
        assertEquals(3,messages.length())
        assertEquals("assistant",messages.getJSONObject(1).getString("role"))
        val user=messages.getJSONObject(2)
        assertEquals("user",user.getString("role"))
        assertEquals(2,user.getJSONArray("content").length())
        assertEquals("b",user.getJSONArray("content").getJSONObject(0).getString("tool_use_id"))
        assertTrue(user.getJSONArray("content").getJSONObject(0).getBoolean("is_error"))
        assertFalse(user.getJSONArray("content").getJSONObject(1).getBoolean("is_error"))
        assertEquals(JSONObject(messagesCalls()).getJSONArray("content").toString(),messages.getJSONObject(1).getJSONArray("content").toString())
    }

    @Test fun refusalAndTruncationDiscardToolsAndCloseHistory() = runTest {
        for ((reason,finish) in listOf("refusal" to ModelFinish.REFUSED,"max_tokens" to ModelFinish.TRUNCATED)) {
            val transport=FakeModelTransport { messagesCalls().replace("\"stop_reason\":\"tool_use\"","\"stop_reason\":\"$reason\"") }
            val session=open(transport)
            val result=session.generate(listOf(ModelInput.User("hello")))
            assertEquals(finish,result.finish); assertTrue(result.calls.isEmpty())
            expectClosed(session); assertEquals(1,transport.bodies.size)
        }
    }

    @Test fun unsupportedBlocksReasonsAndMalformedInputsFailClosed() = runTest {
        val invalid=mutableListOf<String>()
        for(type in listOf("thinking","redacted_thinking","server_tool_use","web_search_tool_result","future_block")) {
            invalid+=messagesText().replace("\"type\":\"text\"","\"type\":\"$type\"")
        }
        for(reason in listOf("pause_turn","stop_sequence","future_reason","tool_use")) {
            invalid+=messagesText().replace("end_turn",reason)
        }
        invalid+=messagesCalls().replace("\"stop_reason\":\"tool_use\"","\"stop_reason\":\"end_turn\"")
        invalid+=messagesCalls().replace("{\"value\":\"one\"}","\"invalid object\"")
        invalid+=messagesCalls().replace("\"id\":\"a\"","\"id\":\"\"")
        invalid+=messagesCalls().replace("\"id\":\"a\"","\"id\":\"${"x".repeat(257)}\"")
        invalid+=messagesText().replace("\"role\":\"assistant\"","\"role\":\"user\"")
        for(body in invalid) {
            val transport=FakeModelTransport { body }; val session=open(transport)
            try { session.generate(listOf(ModelInput.User("hello"))); fail("Expected rejection") }
            catch(error:ModelFailure) { assertEquals(ModelErrorCode.PROTOCOL,error.code); assertNull(error.cause) }
            expectClosed(session); assertEquals(1,transport.bodies.size)
        }
    }

    @Test fun usageAndTextBlocksAreDecodedWithoutInventingTotal() = runTest {
        val body=JSONObject(messagesText("one")).put("usage",JSONObject().put("input_tokens",11).put("output_tokens",7))
        body.getJSONArray("content").put(JSONObject().put("type","text").put("text","two"))
        val session=open(FakeModelTransport { body.toString() })
        val turn=session.generate(listOf(ModelInput.User("hello")))
        assertEquals("onetwo",turn.text); assertEquals(TokenUsage(11,7,null),turn.usage)
        session.close()
    }

    private suspend fun expectClosed(session:CloudModelSession) {
        try { session.generate(listOf(ModelInput.User("again"))); fail("Expected closed") }
        catch(error:ModelFailure) { assertEquals(ModelErrorCode.SESSION_CLOSED,error.code) }
    }
}
internal fun messagesText(text:String="done")="""{"type":"message","role":"assistant","content":[{"type":"text","text":${JSONObject.quote(text)}}],"stop_reason":"end_turn"}"""
internal fun messagesCalls()="""{"type":"message","role":"assistant","content":[{"type":"text","text":"checking"},{"type":"tool_use","id":"a","name":"analysis_echo","input":{"value":"one"}},{"type":"tool_use","id":"b","name":"analysis_echo","input":{"value":"two"}}],"stop_reason":"tool_use"}"""
