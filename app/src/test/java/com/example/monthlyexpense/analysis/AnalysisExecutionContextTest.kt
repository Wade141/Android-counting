package com.example.monthlyexpense.analysis

import androidx.lifecycle.ViewModelStore
import com.example.monthlyexpense.analysis.runtime.AnalysisAgentRuntime
import com.example.monthlyexpense.analysis.runtime.RunLimits
import com.example.monthlyexpense.analysis.session.AnalysisSessionController
import com.example.monthlyexpense.analysis.session.SessionPreparer
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.coroutines.ContinuationInterceptor

@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisExecutionContextTest {
    @Test fun realControllerRunsPreparationAndModelTransportOnIoNotMain()=runTest {
        val main=StandardTestDispatcher(testScheduler,"ui")
        val io=StandardTestDispatcher(testScheduler,"io")
        Dispatchers.setMain(main)
        var preparationContext:ContinuationInterceptor?=null
        var modelContext:ContinuationInterceptor?=null
        val model=ScriptModel { modelContext=currentCoroutineContext()[ContinuationInterceptor]; answer() }
        val settings=TestSettings()
        val controller=AnalysisSessionController(SessionPreparer { _,_->
            preparationContext=currentCoroutineContext()[ContinuationInterceptor]; prepared(model)
        },TestGuard(),settings,AnalysisAgentRuntime(RunLimits(),agentClock))
        val vm=AnalysisViewModel(controller,controller,controller,settings,io,agentClock)
        val store=ViewModelStore().apply { put("analysis",vm) }
        try {
            runCurrent(); vm.setConsent(true); vm.startNewSession(); runCurrent()
            assertTrue(vm.send("local context test")); runCurrent()
            assertEquals(1,model.inputs.size)
            assertSame("Credential reads inside model.generate must not inherit Main",io,modelContext)
            assertSame(io,preparationContext)
        } finally { store.clear(); runCurrent(); Dispatchers.resetMain() }
    }
}
