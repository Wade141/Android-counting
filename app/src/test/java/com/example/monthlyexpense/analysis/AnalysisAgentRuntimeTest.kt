package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.engine.DefaultAnalysisQueryFactory
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.provider.DefaultCloudModelFactory
import com.example.monthlyexpense.analysis.runtime.*
import com.example.monthlyexpense.analysis.runtime.api.*
import com.example.monthlyexpense.analysis.session.*
import com.example.monthlyexpense.analysis.session.api.*
import com.example.monthlyexpense.analysis.tools.DefaultToolSessionFactory
import com.example.monthlyexpense.analysis.tools.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk=[35], application=android.app.Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisAgentRuntimeTest {
    private fun runtime() = AnalysisAgentRuntime(RunLimits(),agentClock)
    @Test fun correctableErrorsAreMarkedAndSuccessfulResultsAreNot() = runTest {
        val tools=CountingTools { ToolResult(it.callId,"{}",null,
            if(it.callId=="bad") ToolResultStatus.CORRECTABLE_ERROR else ToolResultStatus.SUCCESS) }
        var step=0
        val model=ScriptModel { input -> if(step++==0) {
            calls(ToolCall("bad","echo","1"),ToolCall("good","echo","2"))
        } else {
            assertEquals(listOf(true,false),input.map { (it as ModelInput.ToolOutput).isError }); answer()
        } }
        assertEquals(AgentEvent.Finished(AgentFinishReason.COMPLETED),runtime().run(AgentRunRequest("errors","hi"),model,tools).toList().last())
    }

    @Test fun messagesAdapterUsesReadOnlyToolsAndPreservesStatistics() = runTest {
        val tools=DefaultToolSessionFactory(DefaultAnalysisQueryFactory(),StandardTestDispatcher(testScheduler)).bind(QueryFixtures.snapshot())
        var step=0
        val transport=FakeModelTransport { body -> if(step++==0) {
            """{"type":"message","role":"assistant","content":[{"type":"tool_use","id":"summary","name":"summarize_expenses","input":{"scope":"ALL"}}],"stop_reason":"tool_use"}"""
        } else {
            val result=org.json.JSONObject(body).getJSONArray("messages").getJSONObject(2).getJSONArray("content").getJSONObject(0)
            assertEquals("summary",result.getString("tool_use_id")); assertFalse(result.getBoolean("is_error"))
            assertTrue(result.getString("content").contains("30000"))
            messagesText("Summary [E1]")
        } }
        val model=DefaultCloudModelFactory(transport).open(modelProfile(com.example.monthlyexpense.analysis.settings.api.ApiProtocol.ANTHROPIC_MESSAGES),"rules",tools.definitions)
        val events=runtime().run(AgentRunRequest("messages","summary"),model,tools).toList()
        assertEquals(30000L,(events.filterIsInstance<AgentEvent.EvidenceAdded>().single().evidence.payload as EvidencePayload.Summary).result.totalCents)
        assertEquals(AgentEvent.Finished(AgentFinishReason.COMPLETED),events.last())
        assertEquals(2,transport.bodies.size)
        model.close(); tools.close()
    }
    @Test fun realToolsProducePairedSummaryComparisonAndOnlyOneFinalAnswer() = runTest {
        val tools = DefaultToolSessionFactory(DefaultAnalysisQueryFactory(),StandardTestDispatcher(testScheduler)).bind(QueryFixtures.snapshot())
        var step=0
        val model=ScriptModel { input -> when(step++) {
            0 -> { assertEquals(listOf(ModelInput.User("compare")),input); calls(ToolCall("a","summarize_expenses","""{"scope":"ALL"}""")) }
            1 -> { assertEquals("a",(input.single() as ModelInput.ToolOutput).callId); calls(ToolCall("b","compare_periods","""{"scope":"ALL"}""")) }
            else -> { assertEquals("b",(input.single() as ModelInput.ToolOutput).callId); answer("See [E1] [E2] [E999]") }
        } }
        val events=runtime().run(AgentRunRequest("r","compare"),model,tools).toList()
        val evidence=events.filterIsInstance<AgentEvent.EvidenceAdded>().map { it.evidence }
        assertEquals(30000L,(evidence[0].payload as EvidencePayload.Summary).result.totalCents)
        assertEquals(30000L,(evidence[1].payload as EvidencePayload.Comparison).result.deltaCents)
        assertEquals(listOf("E1","E2"),events.filterIsInstance<AgentEvent.AnswerReady>().single().evidenceIds)
        assertEquals(AgentEvent.Finished(AgentFinishReason.COMPLETED),events.last())
        assertEquals(3,model.inputs.size)
    }
    @Test fun seventhRequestThirteenthToolAndThirdCorrectionAreStopped() = runTest {
        for (mode in listOf("models","tools","corrections")) {
            var index=0
            val tools=CountingTools { ToolResult(it.callId,"{}",null,if(mode=="corrections") ToolResultStatus.CORRECTABLE_ERROR else ToolResultStatus.SUCCESS) }
            val model=ScriptModel { index++; calls(*(1..if(mode=="tools") 7 else 1).map { ToolCall("$index-$it","echo","{\"n\":$index,\"i\":$it}") }.toTypedArray()) }
            val events=runtime().run(AgentRunRequest(mode,"hi"),model,tools).toList()
            assertEquals(AgentEvent.Finished(AgentFinishReason.LIMIT_REACHED),events.last())
            assertEquals(when(mode){"models"->6;"tools"->12;else->3},tools.count)
            assertTrue(model.inputs.size<=6)
            if(mode=="corrections") assertEquals(3,model.inputs.size)
        }
    }
    @Test fun duplicateIdsReuseResult_changedArgumentsFail_repeatedNewIdsStop() = runTest {
        for(mode in listOf("cache","changed","repeat")) {
            var n=0; val tools=CountingTools()
            val model=ScriptModel { n++; if(mode=="cache" && n==3) answer() else calls(ToolCall(if(mode=="repeat") "$n" else "a","echo",if(mode=="changed") "$n" else "{}")) }
            val events=runtime().run(AgentRunRequest(mode,"hi"),model,tools).toList()
            assertEquals(if(mode=="repeat") 2 else 1,tools.count)
            assertEquals(when(mode){"cache"->AgentFinishReason.COMPLETED;"changed"->AgentFinishReason.MODEL_FAILED;else->AgentFinishReason.LIMIT_REACHED},(events.last() as AgentEvent.Finished).reason)
        }
    }
    @Test fun unknownToolsAndPermissionDenialsNeverBecomeEvidence() = runTest {
        for(name in listOf("deleteExpense","executeSql","readKey","search_expenses")) {
            val tools=DefaultToolSessionFactory(DefaultAnalysisQueryFactory(),StandardTestDispatcher(testScheduler)).bind(QueryFixtures.snapshot(grant=DataGrant(QueryFixtures.range,false,false)))
            val events=runtime().run(AgentRunRequest(name,"hi"),ScriptModel { calls(ToolCall("x",name,"""{"scope":"ALL"}""")) },tools).toList()
            assertFalse(events.any { it is AgentEvent.EvidenceAdded || it is AgentEvent.AnswerReady })
            assertEquals(AgentEvent.Finished(AgentFinishReason.TOOL_FAILED),events.last())
        }
    }
    @Test fun noToolsMeansNoVerifiedReferences_andTimeoutDoesNotSwallowExternalCancellation() = runTest {
        val events=runtime().run(AgentRunRequest("r","hi"),ScriptModel { answer("[E1]") },CountingTools()).toList()
        assertTrue(events.filterIsInstance<AgentEvent.AnswerReady>().single().evidenceIds.isEmpty())
        val slow=ScriptModel { awaitCancellation() }
        val timed=runtime().run(AgentRunRequest("r2","hi"),slow,CountingTools()).toList()
        assertEquals(180000,testScheduler.currentTime)
        assertEquals(AgentEvent.Finished(AgentFinishReason.LIMIT_REACHED),timed.last())
        val job=async { runtime().run(AgentRunRequest("r3","hi"),ScriptModel { awaitCancellation() },CountingTools()).toList() }
        runCurrent(); job.cancelAndJoin(); assertTrue(job.isCancelled)
    }

    @Test fun multipleCallsArePairedInOneContinuationAndUsageIsAccumulated() = runTest {
        var turn=0
        val model=ScriptModel { input -> if(turn++==0) {
            calls(ToolCall("a","echo","1"),ToolCall("b","echo","2")).copy(usage=TokenUsage(10,3,13))
        } else {
            assertEquals(listOf("a","b"),input.map { (it as ModelInput.ToolOutput).callId })
            answer().copy(usage=TokenUsage(20,4,24))
        } }
        val events=runtime().run(AgentRunRequest("multi","hi"),model,CountingTools()).toList()
        assertEquals(TokenUsage(30,7,37),events.filterIsInstance<AgentEvent.AnswerReady>().single().usage)
    }

    @Test fun equivalentJsonArgumentsCannotBypassRepetitionLimit() = runTest {
        val tools=DefaultToolSessionFactory(DefaultAnalysisQueryFactory(),StandardTestDispatcher(testScheduler)).bind(QueryFixtures.snapshot())
        val variants=listOf("""{"scope":"ALL","filter":{}}""", """{ "filter" : {}, "scope" : "ALL" }""", """{"scope":"ALL", "filter": {}}""")
        var turn=0
        val events=runtime().run(AgentRunRequest("canonical","hi"),ScriptModel {
            calls(ToolCall("${turn++}","summarize_expenses",variants[(turn-1)%3]))
        },tools).toList()
        assertEquals(2,events.filterIsInstance<AgentEvent.EvidenceAdded>().size)
        assertEquals(AgentEvent.Finished(AgentFinishReason.LIMIT_REACHED),events.last())
    }

    @Test fun slowToolIsCooperativelyCancelledAndTruncationCannotComplete() = runTest {
        var cleaned=false
        val tools=CountingTools { try { awaitCancellation() } finally { cleaned=true } }
        val events=runtime().run(AgentRunRequest("slow","hi"),ScriptModel { calls(ToolCall("a","echo","{}")) },tools).toList()
        assertTrue(cleaned); assertEquals(AgentEvent.Finished(AgentFinishReason.LIMIT_REACHED),events.last())
        for(finish in listOf(ModelFinish.TRUNCATED,ModelFinish.REFUSED)) {
            val incomplete=runtime().run(AgentRunRequest(finish.name,"hi"),ScriptModel { answer("partial").copy(finish=finish) },CountingTools()).toList()
            assertFalse(incomplete.any { it is AgentEvent.AnswerReady })
            assertNotEquals(AgentEvent.Finished(AgentFinishReason.COMPLETED),incomplete.last())
        }
    }

    @Test fun coldRunOnlyExecutesOnceAndMissingUsageStaysUnknown() = runTest {
        var step=0
        val model=ScriptModel { if(step++==0) calls(ToolCall("a","echo","{}")) else answer().copy(usage=TokenUsage(1,2,3)) }
        val flow=runtime().run(AgentRunRequest("cold","hi"),model,CountingTools())
        assertTrue(model.inputs.isEmpty())
        assertEquals(TokenUsage(null,null,null),flow.toList().filterIsInstance<AgentEvent.AnswerReady>().single().usage)
        val again=flow.toList()
        assertEquals(2,model.inputs.size)
        assertEquals(listOf(AgentEvent.Finished(AgentFinishReason.INTERNAL_ERROR)),again)
    }

    @Test fun exhaustionRetainsVerifiedCardsAndExplicitRetryUsesFreshProtocolAndEvidenceIds() = runTest {
        var preparations=0; val models=mutableListOf<ScriptModel>(); val bound=mutableListOf<ToolSession>()
        val controller=AnalysisSessionController(SessionPreparer { _,_->
            val snapshot=QueryFixtures.snapshot(id="snapshot-${++preparations}")
            val tools=DefaultToolSessionFactory(DefaultAnalysisQueryFactory(),StandardTestDispatcher(testScheduler)).bind(snapshot)
            bound+=tools
            var step=0
            val attempt=preparations
            val model=ScriptModel {
                if(attempt>1 && step>0) answer("fresh [E1] and unknown [E7] [E999]")
                else calls(ToolCall("call-${++step}","summarize_expenses","""{"scope":"ALL","filter":{"keyword":"$step"}}"""))
            }
            models+=model; prepared(model,tools,snapshot.token.snapshotId)
        },TestGuard(),TestSettings(),runtime())
        controller.activate(backgroundScope)
        controller.startNewSession(DataGrant(QueryFixtures.range,false,false)); controller.send("exhaust"); runCurrent()
        assertEquals(AnalysisSessionStatus.LimitReached,controller.state.value.status)
        assertEquals(6,controller.state.value.evidence.size)
        assertEquals(1,controller.state.value.messages.size)
        assertEquals(1,models[0].closed)
        assertThrows(ToolSessionException::class.java) { bound[0].beginTurn("after-close") }
        assertTrue(controller.send("no automatic retry") is SessionCommandResult.Rejected)
        controller.startNewSession(DataGrant(QueryFixtures.range,false,false)); controller.send("fresh question"); runCurrent()
        assertEquals(AnalysisSessionStatus.Completed,controller.state.value.status)
        assertEquals(listOf(ModelInput.User("fresh question")),models[1].inputs.first())
        val message=controller.state.value.messages.last()
        assertEquals(listOf("E7"),message.evidenceIds)
        assertEquals("fresh [E7] and unknown （未验证引用 E7） （未验证引用 E999）",message.text)
        assertEquals(7,controller.state.value.evidence.size)
        controller.close()
    }

    @Test fun successfulFollowupsReuseProtocolButChangingDestinationNeverReplaysOldHistory() = runTest {
        val transport=FakeModelTransport { responsesText("answer") }
        val factory=DefaultCloudModelFactory(transport); val settings=TestSettings(); var preparations=0
        val controller=AnalysisSessionController(SessionPreparer { selected,_->
            preparations++; val tools=CountingTools()
            prepared(factory.open(selected.profile,"prompt",tools.definitions),tools,"snapshot-$preparations")
        },TestGuard(),settings,runtime())
        controller.activate(backgroundScope)
        controller.startNewSession(DataGrant(QueryFixtures.range,false,false))
        controller.send("old-private-question"); runCurrent()
        controller.send("old-followup"); runCurrent()
        assertEquals(1,preparations)
        assertTrue(transport.bodies[1].contains("old-private-question"))
        settings.change(modelProfile(root="https://different.test/v1")); runCurrent()
        assertTrue(controller.state.value.messages.isEmpty())
        assertTrue(controller.send("blocked") is SessionCommandResult.Rejected)
        controller.startNewSession(DataGrant(QueryFixtures.range,false,false)); controller.send("new-question"); runCurrent()
        assertEquals(2,preparations)
        assertEquals("https://different.test/v1",transport.profiles.last().apiRoot)
        assertFalse(transport.bodies.last().contains("old-private-question"))
        assertFalse(transport.bodies.last().contains("old-followup"))
        assertTrue(transport.bodies.last().contains("new-question"))
        controller.close()
    }

    @Test fun cachedInvalidCallStillConsumesCorrectionFeedbackBudget() = runTest {
        val tools=CountingTools { ToolResult(it.callId,"{}",null,ToolResultStatus.CORRECTABLE_ERROR) }
        val model=ScriptModel { calls(ToolCall("same","echo","{}")) }
        val events=runtime().run(AgentRunRequest("cached-error","hi"),model,tools).toList()
        assertEquals(1,tools.count)
        assertEquals(3,model.inputs.size)
        assertEquals(AgentEvent.Finished(AgentFinishReason.LIMIT_REACHED),events.last())
    }
}
