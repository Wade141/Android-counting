package com.example.monthlyexpense.analysis

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.*
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.runtime.*
import com.example.monthlyexpense.analysis.session.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk=[35],application=Application::class)
class AnalysisActivityTest {
    @get:Rule(order=0) val isolation:org.junit.rules.TestRule=com.example.monthlyexpense.ui.ComposeDispatcherIsolationRule()
    @get:Rule(order=1) val compose=createEmptyComposeRule()
    private fun launch():ActivityScenario<FixtureAnalysisActivity> {
        val context=ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context,FixtureAnalysisActivity::class.java))
        return ActivityScenario.launch(Intent(context,FixtureAnalysisActivity::class.java).putExtra("apiKey","ignored-key").putExtra("chat","ignored-history"))
    }
    @Before fun reset() { FixtureAnalysisActivity.model=ScriptModel { awaitCancellation() } }
    @Test fun explicitClearImmediatelyRemovesHistoryAndRevokesConsent() {
        launch().use { scenario ->
            compose.waitForIdle()
            lateinit var vm:AnalysisViewModel
            scenario.onActivity { vm=ViewModelProvider(it)[AnalysisViewModel::class.java]; vm.setConsent(true); vm.startNewSession() }
            compose.waitForIdle(); scenario.onActivity { assertTrue(vm.send("private question")) }; compose.waitForIdle()
            compose.onNodeWithText("清空会话").performClick(); compose.waitForIdle()
            scenario.onActivity {
                assertTrue(vm.state.value.session.messages.isEmpty()); assertTrue(vm.state.value.session.evidence.isEmpty())
                assertFalse(vm.state.value.consent); assertFalse(vm.state.value.canSend)
                assertNull(vm.state.value.session.sessionInfo)
            }
            assertEquals(1,FixtureAnalysisActivity.model.closed)
        }
    }
    @Test fun settingsNavigationSurvivesRotationAndSensitiveScreenIsProtected() {
        launch().use { scenario ->
            compose.waitForIdle()
            compose.onNodeWithText("模型与分析偏好").performClick()
            compose.onNodeWithText("返回分析").assertExists()
            scenario.recreate(); compose.waitForIdle()
            compose.onNodeWithText("返回分析").assertExists()
            scenario.onActivity { assertTrue(it.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE!=0) }
        }
    }
    @Test fun backClosesActiveRequestAndEntryIsNotExported() {
        launch().use { scenario ->
            compose.waitForIdle()
            scenario.onActivity {
                val vm=ViewModelProvider(it)[AnalysisViewModel::class.java]
                vm.setConsent(true); vm.startNewSession()
            }
            compose.waitForIdle()
            scenario.onActivity { assertTrue(ViewModelProvider(it)[AnalysisViewModel::class.java].send("one")) }
            compose.waitForIdle()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle(); assertEquals(1,FixtureAnalysisActivity.model.closed)
        }
        val context=ApplicationProvider.getApplicationContext<Application>()
        assertFalse(context.packageManager.getActivityInfo(ComponentName(context,AnalysisActivity::class.java),0).exported)
    }
    @Test fun actualActivityRecreationKeepsOneRequestAndBackgroundCancelsIt() {
        lateinit var previous:AnalysisViewModel
        launch().use { scenario ->
            compose.waitForIdle()
            scenario.onActivity { activity ->
                previous=ViewModelProvider(activity)[AnalysisViewModel::class.java]
                previous.setConsent(true); previous.startNewSession()
            }
            compose.waitForIdle()
            scenario.onActivity { assertTrue(previous.send("one question")) }
            compose.waitForIdle(); assertEquals(1,FixtureAnalysisActivity.model.inputs.size)
            scenario.recreate(); compose.waitForIdle()
            scenario.onActivity { assertSame(previous,ViewModelProvider(it)[AnalysisViewModel::class.java]) }
            assertEquals(1,FixtureAnalysisActivity.model.inputs.size); assertEquals(0,FixtureAnalysisActivity.model.closed)
            scenario.moveToState(Lifecycle.State.CREATED); compose.waitForIdle()
            assertEquals(1,FixtureAnalysisActivity.model.closed)
        }
        launch().use { scenario ->
            compose.waitForIdle()
            scenario.onActivity { activity ->
                val fresh=ViewModelProvider(activity)[AnalysisViewModel::class.java]
                assertTrue(fresh.state.value.session.messages.isEmpty()); assertFalse(fresh.state.value.canSend)
            }
            assertEquals(1,FixtureAnalysisActivity.model.inputs.size)
        }
    }
}

/** Uses Android's standard factory override, never a production test hook or mutable container. */
class FixtureAnalysisActivity : AnalysisActivity() {
    override val defaultViewModelProviderFactory:ViewModelProvider.Factory get()=object:ViewModelProvider.Factory {
        override fun <T:ViewModel> create(modelClass:Class<T>):T {
            val settings=UiSettingsPorts()
            val result=when(modelClass) {
                AnalysisViewModel::class.java -> {
                    val controller=AnalysisSessionController(SessionPreparer { _,_->prepared(model) },TestGuard(),settings,AnalysisAgentRuntime(RunLimits(),agentClock))
                    AnalysisViewModel(controller,controller,controller,settings,Dispatchers.Main.immediate,agentClock)
                }
                AnalysisSettingsViewModel::class.java -> AnalysisSettingsViewModel(settings,settings,settings,object:ModelProbe {
                    override suspend fun test(profile:com.example.monthlyexpense.analysis.settings.api.ModelProfile,candidateKey:String?)=ProbeResult.Unsupported
                },Dispatchers.Main.immediate,StaticProviderPresetCatalog())
                else -> error("Unexpected ViewModel")
            }
            return modelClass.cast(result)!!
        }
    }
    companion object { internal lateinit var model:ScriptModel }
}
