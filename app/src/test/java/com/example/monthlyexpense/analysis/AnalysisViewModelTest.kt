package com.example.monthlyexpense.analysis

import androidx.lifecycle.ViewModelStore
import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.session.api.*
import com.example.monthlyexpense.analysis.settings.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisViewModelTest {
    @Test fun defaultGrantIncludesTwelveCalendarMonthsAcrossYearBoundary() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSessionPorts()
        val clock=java.time.Clock.fixed(java.time.Instant.parse("2026-01-02T12:00:00Z"),java.time.ZoneOffset.UTC)
        val vm=AnalysisViewModel(ports,ports,ports,TestSettings(),StandardTestDispatcher(testScheduler),clock)
        val store=ViewModelStore().apply { put("vm",vm) }
        try {
            runCurrent(); assertEquals("2025-02-01",vm.state.value.grant.start)
            assertEquals("2026-01-02",vm.state.value.grant.end)
            assertFalse(vm.state.value.consent); assertFalse(vm.state.value.grant.allowNotes)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
    @Test fun preparationCannotRestartWhileCancelledSnapshotIsReleasing() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSessionPorts().apply { waitForPreparation=true; cleanup=CompletableDeferred() }
        val vm=AnalysisViewModel(ports,ports,ports,TestSettings(),StandardTestDispatcher(testScheduler),agentClock)
        val store=ViewModelStore().apply { put("vm",vm) }
        try {
            runCurrent(); vm.setConsent(true); vm.startNewSession(); runCurrent()
            vm.stop(); runCurrent(); vm.startNewSession(); runCurrent()
            assertEquals(1,ports.starts)
            ports.cleanup!!.complete(Unit); runCurrent()
            assertFalse(vm.state.value.preparing)
        } finally { ports.cleanup!!.complete(Unit); store.clear(); runCurrent(); Dispatchers.resetMain() }
    }
    @Test fun explicitConsentIsRequiredAndChangingGrantBlocksOldSession() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSessionPorts(); val settings=TestSettings()
        val vm=AnalysisViewModel(ports,ports,ports,settings,StandardTestDispatcher(testScheduler),agentClock)
        val store=ViewModelStore().apply { put("vm",vm) }
        try {
            runCurrent(); assertFalse(vm.state.value.canSend); assertFalse(vm.send("no consent"))
            assertEquals(0,ports.starts)
            vm.setConsent(true); vm.startNewSession(); runCurrent()
            assertEquals(1,ports.starts); assertTrue(vm.send("allowed")); assertEquals(1,ports.sends)
            vm.setConsent(false); runCurrent()
            assertFalse(vm.send("withdrawn permission"))
            vm.setConsent(true); vm.startNewSession(); runCurrent()
            vm.updateGrant(vm.state.value.grant.copy(allowDetails=true)); runCurrent()
            assertFalse(vm.state.value.canSend); assertFalse(vm.state.value.consent)
            assertFalse(vm.send("not newly authorized")); assertEquals(2,ports.starts)
            vm.setConsent(true); vm.startNewSession(); runCurrent()
            assertEquals(true,ports.lastGrant!!.allowDetails); assertFalse(ports.lastGrant!!.allowNotes)
            settings.change(); runCurrent(); assertFalse(vm.state.value.canSend)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
    @Test fun rotationDoesNotCancelOrResendButBackgroundAndClearRelease() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSessionPorts()
        val vm=AnalysisViewModel(ports,ports,ports,TestSettings(),StandardTestDispatcher(testScheduler),agentClock)
        val store=ViewModelStore().apply { put("vm",vm) }
        try {
            runCurrent(); vm.setConsent(true); vm.startNewSession(); runCurrent(); vm.send("one")
            vm.onHostStopped(true); assertEquals(0,ports.backgrounds); assertEquals(1,ports.sends)
            vm.onHostStopped(false); assertEquals(1,ports.backgrounds)
            store.clear(); assertEquals(1,ports.closes)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
    @Test fun preparationCancellationAndInvalidDatesCannotTriggerSending() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSessionPorts().apply { waitForPreparation=true }
        val vm=AnalysisViewModel(ports,ports,ports,TestSettings(),StandardTestDispatcher(testScheduler),agentClock)
        val store=ViewModelStore().apply { put("vm",vm) }
        try {
            runCurrent(); vm.updateGrant(vm.state.value.grant.copy(start="invalid")); vm.setConsent(true); vm.startNewSession(); runCurrent()
            assertEquals(0,ports.starts)
            vm.updateGrant(GrantDraft("2026-10-01","2026-10-22")); vm.setConsent(true); vm.startNewSession(); runCurrent()
            vm.onHostStopped(false); runCurrent(); assertTrue(ports.preparationCancelled)
            assertFalse(vm.send("cancelled"))
        } finally { store.clear(); Dispatchers.resetMain() }
    }
}

internal class UiSessionPorts : AnalysisSessionStatePort,AnalysisSessionCommands,AnalysisSessionLifecycle {
    override val state=MutableStateFlow(AnalysisSessionState())
    var starts=0; var sends=0; var backgrounds=0; var closes=0; var lastGrant:DataGrant?=null
    var waitForPreparation=false; var preparationCancelled=false
    var cleanup:CompletableDeferred<Unit>?=null
    override fun activate(scope:CoroutineScope) { }
    override suspend fun startNewSession(grant:DataGrant):SessionCommandResult {
        starts++; lastGrant=grant
        if(waitForPreparation) try { awaitCancellation() } finally {
            preparationCancelled=true; withContext(NonCancellable) { cleanup?.await() }
        }
        state.value=AnalysisSessionState(sessionInfo=prepared(ScriptModel { answer() }).displayInfo)
        return SessionCommandResult.Accepted
    }
    override fun send(question:String):SessionCommandResult { sends++; return SessionCommandResult.Accepted }
    override fun cancel() { state.value=state.value.copy(status=AnalysisSessionStatus.Cancelled) }
    override fun clearSession() { state.value=AnalysisSessionState() }
    override fun onBackground() { backgrounds++; cancel() }
    override fun close() { closes++ }
}
