package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.data.api.*
import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.runtime.api.*
import com.example.monthlyexpense.analysis.session.*
import com.example.monthlyexpense.analysis.session.api.*
import com.example.monthlyexpense.analysis.tools.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisSessionControllerTest {
    private val grant=DataGrant(QueryFixtures.range,false,false)
    @Test fun clearDisposesAndDropsHistoryButAllowsFreshExplicitSession() = runTest {
        val models=mutableListOf<ScriptModel>()
        val controller=AnalysisSessionController(SessionPreparer { _,_->
            ScriptModel { answer() }.also(models::add).let { prepared(it) }
        },TestGuard(),TestSettings(),runner { _,_-> })
        controller.activate(backgroundScope)
        try {
            controller.startNewSession(grant); controller.send("first"); runCurrent()
            assertTrue(controller.state.value.messages.isNotEmpty())
            controller.clearSession()
            assertEquals(AnalysisSessionState(),controller.state.value)
            assertEquals(1,models.single().closed)
            controller.startNewSession(grant); controller.send("second"); runCurrent()
            assertEquals(2,models.size)
            assertFalse(controller.state.value.messages.any { it.text=="first" })
        } finally { controller.close() }
    }
    private fun runner(action:suspend (CloudModelSession,ToolSession)->Unit)=object:AgentRunner {
        override fun run(request:AgentRunRequest,model:CloudModelSession,tools:ToolSession)=flow {
            action(model,tools); emit(AgentEvent.AnswerReady("done",emptyList(),null)); emit(AgentEvent.Finished(AgentFinishReason.COMPLETED))
        }
    }
    @Test fun oneTaskAdmission_cancellationWaitsForCleanup_andNoAutomaticRetry() = runTest {
        val model=ScriptModel { awaitCancellation() }; val tools=CountingTools(); var preparations=0
        val preparer=SessionPreparer { _,_->preparations++; prepared(model,tools) }
        val controller=AnalysisSessionController(preparer,TestGuard(),TestSettings(),runner { m,_->m.generate(listOf(ModelInput.User("hi"))) })
        assertEquals(SessionCommandResult.Rejected(SessionRejectCode.NOT_ACTIVE),controller.send("hi"))
        controller.activate(backgroundScope); controller.activate(backgroundScope)
        assertEquals(SessionCommandResult.Accepted,controller.startNewSession(grant))
        assertEquals(SessionCommandResult.Accepted,controller.send("hi"))
        assertEquals(SessionCommandResult.Rejected(SessionRejectCode.BUSY),controller.send("again"))
        runCurrent(); controller.cancel()
        assertEquals(SessionCommandResult.Rejected(SessionRejectCode.BUSY),controller.send("again"))
        runCurrent(); assertEquals(AnalysisSessionStatus.Cancelled,controller.state.value.status)
        assertEquals(1,model.closed); assertEquals(1,tools.closed); assertEquals(1,preparations)
        controller.close(); controller.close()
    }
    @Test fun restoreClearsDisplay_andOrdinaryChangesRetainOnlyStaleHistory() = runTest {
        for(restore in listOf(false,true)) {
            val guard=TestGuard(); val model=ScriptModel { answer() }
            val controller=AnalysisSessionController(SessionPreparer { _,_->prepared(model) },guard,TestSettings(),runner { _,_-> })
            controller.activate(backgroundScope); controller.startNewSession(grant); controller.send("hello"); runCurrent()
            assertEquals(AnalysisSessionStatus.Completed,controller.state.value.status)
            if(restore) guard.current=false else guard.version=guard.version.copy(ledger=1)
            guard.invalidations.emit(if(restore) LedgerInvalidation.BOOK_RESTORED else LedgerInvalidation.LEDGER_CHANGED); runCurrent()
            assertEquals(AnalysisSessionStatus.DataChanged,controller.state.value.status)
            assertEquals(restore,controller.state.value.messages.isEmpty())
            assertEquals(SessionCommandResult.Rejected(SessionRejectCode.STALE_DATA),controller.send("next"))
            controller.close()
        }
    }
    @Test fun settingsChangeDuringHttp_cancelsAndClearsWithoutPublishingLateAnswer() = runTest {
        val settings=TestSettings(); val model=ScriptModel { awaitCancellation() }
        val controller=AnalysisSessionController(SessionPreparer { _,_->prepared(model) },TestGuard(),settings,runner { m,_->m.generate(listOf(ModelInput.User("hi"))) })
        controller.activate(backgroundScope); controller.startNewSession(grant); controller.send("hello"); runCurrent()
        settings.change(); runCurrent()
        assertTrue(controller.state.value.messages.isEmpty()); assertEquals(1,model.closed)
        controller.close()
    }
    @Test fun synchronousRevisionFenceStopsRequestBeforeObserverRuns() = runTest {
        val guard=TestGuard(); val settings=TestSettings(); val model=ScriptModel { answer() }
        val controller=AnalysisSessionController(SessionPreparer { _,_->prepared(model) },guard,settings,runner { m,_->m.generate(listOf(ModelInput.User("hi"))) })
        controller.activate(backgroundScope); controller.startNewSession(grant)
        guard.version=guard.version.copy(ledger=1)
        controller.send("hello"); runCurrent()
        assertEquals(0,model.inputs.size); assertFalse(controller.state.value.messages.any { it.role==DisplayRole.ASSISTANT })
        controller.close()
    }

    @Test fun cancellingBeforeTheDispatchedBodyStartsStillReleasesBothSessions() = runTest {
        for (operation in listOf("cancel", "close", "background")) {
            val model=ScriptModel { answer() }; val tools=CountingTools()
            val controller=AnalysisSessionController(SessionPreparer { _,_->prepared(model,tools) },TestGuard(),TestSettings(),runner { _,_-> })
            controller.activate(backgroundScope); controller.startNewSession(grant); controller.send("hello")
            when(operation) { "cancel"->controller.cancel(); "close"->controller.close(); else->controller.onBackground() }
            runCurrent()
            assertEquals(operation,1,model.closed); assertEquals(operation,1,tools.closed)
            assertTrue(model.inputs.isEmpty())
            controller.close()
        }
    }

    @Test fun finalCommitFenceRejectsAnswerEvenAfterAllReadsPassed() = runTest {
        val guard=TestGuard(); val model=ScriptModel { answer() }
        val fake=object:AgentRunner {
            override fun run(request:AgentRunRequest,model:CloudModelSession,tools:ToolSession)=flow {
                emit(AgentEvent.AnswerReady("late",emptyList(),null))
                emit(AgentEvent.Finished(AgentFinishReason.COMPLETED))
                guard.rejectCommit=true
            }
        }
        val controller=AnalysisSessionController(SessionPreparer { _,_->prepared(model) },guard,TestSettings(),fake)
        controller.activate(backgroundScope); controller.startNewSession(grant); controller.send("hello"); runCurrent()
        assertEquals(AnalysisSessionStatus.DataChanged,controller.state.value.status)
        assertTrue(controller.state.value.messages.isEmpty()); assertEquals(1,model.closed)
        controller.close()
    }

    @Test fun preparationAdmissionAndRevisionChangesCloseUnpublishedResources() = runTest {
        val entered=CompletableDeferred<Unit>(); val resume=CompletableDeferred<Unit>()
        val settings=TestSettings(); val model=ScriptModel { answer() }; val tools=CountingTools()
        val controller=AnalysisSessionController(SessionPreparer { _,_->
            entered.complete(Unit); resume.await(); settings.change(); prepared(model,tools)
        },TestGuard(),settings,runner { _,_-> })
        controller.activate(backgroundScope)
        val preparing=async { controller.startNewSession(grant) }; entered.await()
        assertEquals(SessionCommandResult.Rejected(SessionRejectCode.BUSY),controller.send("hello"))
        assertEquals(SessionCommandResult.Rejected(SessionRejectCode.BUSY),controller.startNewSession(grant))
        resume.complete(Unit)
        try { preparing.await() } catch(_:CancellationException) { }
        runCurrent()
        assertEquals(1,model.closed); assertEquals(1,tools.closed)
        assertNull(controller.state.value.sessionInfo); assertTrue(controller.state.value.messages.isEmpty())
        controller.close()
    }

    @Test fun activationBindsToExactlyOneParentAndParentCancellationClosesIdleResources() = runTest {
        val lifetime=Job(); val scope=CoroutineScope(coroutineContext + lifetime)
        val model=ScriptModel { answer() }; val tools=CountingTools()
        val controller=AnalysisSessionController(SessionPreparer { _,_->prepared(model,tools) },TestGuard(),TestSettings(),runner { _,_-> })
        controller.activate(scope)
        assertThrows(IllegalArgumentException::class.java) { controller.activate(backgroundScope) }
        controller.startNewSession(grant)
        lifetime.cancel(); runCurrent()
        assertEquals(1,model.closed); assertEquals(1,tools.closed)
        assertEquals(SessionCommandResult.Rejected(SessionRejectCode.CLOSED),controller.send("hello"))
        assertThrows(IllegalStateException::class.java) { controller.activate(scope) }
    }

    @Test fun toolAdmissionRejectsBothBeforeExecutionAndAfterAConcurrentChange() = runTest {
        for(before in listOf(false,true)) {
            val guard=TestGuard(); val tools=CountingTools {
                guard.version=guard.version.copy(ledger=1)
                ToolResult(it.callId,"{}",null,ToolResultStatus.SUCCESS)
            }
            var sawResult=false
            val controller=AnalysisSessionController(SessionPreparer { _,_->prepared(ScriptModel { answer() },tools) },guard,TestSettings(),runner { _,t ->
                if(before) guard.version=guard.version.copy(ledger=1)
                t.execute(ToolCall("a","echo","{}")); sawResult=true
            })
            controller.activate(backgroundScope); controller.startNewSession(grant); controller.send("hi"); runCurrent()
            assertEquals(if(before) 0 else 1,tools.count); assertFalse(sawResult)
            assertEquals(AnalysisSessionStatus.DataChanged,controller.state.value.status)
            assertFalse(controller.state.value.messages.any { it.role==DisplayRole.ASSISTANT })
            controller.close()
        }
    }

    @Test fun immediateRestartAfterConfigurationChangeClearsHistoryBeforeObserverRuns() = runTest {
        val settings=TestSettings()
        val controller=AnalysisSessionController(SessionPreparer { _,_->prepared(ScriptModel { answer() }) },TestGuard(),settings,runner { _,_-> })
        controller.activate(backgroundScope); controller.startNewSession(grant); controller.send("old-question"); runCurrent()
        assertEquals(2,controller.state.value.messages.size)
        settings.change()
        // No dispatcher drain: startNewSession must enforce the display boundary synchronously.
        assertEquals(SessionCommandResult.Accepted,controller.startNewSession(grant))
        assertTrue(controller.state.value.messages.isEmpty())
        controller.close()
    }
}
