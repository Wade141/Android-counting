package com.example.monthlyexpense.analysis

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import com.example.monthlyexpense.analysis.prompt.api.PromptDefaults
import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.ui.*
import com.example.monthlyexpense.ui.ExpenseAppTheme
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w360dp-h800dp",application=android.app.Application::class)
class AnalysisUiTest {
    @Test fun applyingPresetsClearsCandidateForChangedDestinationWithoutSavingOrProbing() {
        val ports=UiSettingsPorts(); var probes=0
        val vm=AnalysisSettingsViewModel(ports,ports,ports,object:com.example.monthlyexpense.analysis.provider.api.ModelProbe {
            override suspend fun test(profile:ModelProfile,candidateKey:String?):com.example.monthlyexpense.analysis.provider.api.ProbeResult {
                probes++; return com.example.monthlyexpense.analysis.provider.api.ProbeResult.Unsupported
            }
        },kotlinx.coroutines.Dispatchers.Main.immediate,StaticProviderPresetCatalog())
        val store=androidx.lifecycle.ViewModelStore().apply { put("settings",vm) }
        try {
            compose.setContent { val state by vm.state.collectAsState(); ExpenseAppTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    AnalysisProfileEditor(state,vm::updateDraft,vm::saveProfile,vm::testConnection)
                }
            } }
            compose.runOnIdle { vm.editProfile("profile") }
            for((label,root,protocol) in listOf(Triple("anthropic","https://api.anthropic.com/v1",ApiProtocol.ANTHROPIC_MESSAGES),
                Triple("deepseek","https://api.deepseek.com",ApiProtocol.CHAT_COMPLETIONS),Triple("openai","https://api.openai.com/v1",ApiProtocol.RESPONSES))) {
                compose.onNodeWithTag("analysis-key").performScrollTo().performTextInput("temporary-secret")
                compose.runOnIdle { vm.applyPreset(label) }
                compose.runOnIdle {
                    assertEquals(root,vm.state.value.draft.apiRoot); assertEquals(protocol,vm.state.value.draft.protocol)
                    assertEquals("provider-$label",vm.state.value.draft.id); assertEquals(0,ports.saves); assertEquals(0,probes)
                }
                assertEquals("",compose.onNodeWithTag("analysis-key").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
                compose.onNodeWithText("API Key 已保存；留空保留").assertDoesNotExist()
            }
            compose.onNodeWithText("CHAT_COMPLETIONS").assertDoesNotExist()
            compose.onNodeWithTag("analysis-api-path").performScrollTo().performTextInput("/chat/completions")
            compose.runOnIdle { assertEquals(ApiProtocol.CHAT_COMPLETIONS,vm.state.value.draft.protocol) }
        } finally { compose.runOnIdle { store.clear() } }
    }
    @Test fun threeProtocolsAreSelectableAndAuthenticationIsRestricted() {
        var state by mutableStateOf(AnalysisSettingsUiState())
        compose.setContent { ExpenseAppTheme {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                AnalysisProfileEditor(state,{state=state.copy(draft=it)},{},{})
            }
        } }
        compose.onNodeWithText("CHAT_COMPLETIONS").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(ApiProtocol.CHAT_COMPLETIONS,state.draft.profile().protocol)
        }
        compose.onNodeWithText("ANTHROPIC_MESSAGES").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(ApiAuthScheme.X_API_KEY,state.draft.authScheme) }
        compose.onNodeWithTag("analysis-auth-BEARER").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(ApiAuthScheme.BEARER,state.draft.authScheme) }
        compose.onNodeWithText("RESPONSES").performScrollTo().performClick()
        compose.onNodeWithTag("analysis-auth-X_API_KEY").assertDoesNotExist()
        compose.runOnIdle { assertEquals(ApiProtocol.RESPONSES,state.draft.protocol); assertEquals(ApiAuthScheme.BEARER,state.draft.authScheme) }
    }
    @get:Rule(order=0) val isolation:org.junit.rules.TestRule=com.example.monthlyexpense.ui.ComposeDispatcherIsolationRule()
    @get:Rule(order=1) val compose=createComposeRule()
    @Test fun candidateCanBeTestedThenSavedWithoutLosingItsPasswordInput() {
        val ports=UiSettingsPorts(); var probes=0
        val vm=AnalysisSettingsViewModel(ports,ports,ports,object:com.example.monthlyexpense.analysis.provider.api.ModelProbe {
            override suspend fun test(profile:ModelProfile,candidateKey:String?):com.example.monthlyexpense.analysis.provider.api.ProbeResult {
                assertEquals("tested-replacement",candidateKey)
                assertEquals(ApiProtocol.ANTHROPIC_MESSAGES,profile.protocol)
                assertEquals(ApiAuthScheme.X_API_KEY,profile.authScheme)
                probes++
                return com.example.monthlyexpense.analysis.provider.api.ProbeResult.Supported
            }
        },kotlinx.coroutines.Dispatchers.Main.immediate,StaticProviderPresetCatalog())
        val store=androidx.lifecycle.ViewModelStore().apply { put("settings",vm) }
        try {
            compose.setContent { val state by vm.state.collectAsState(); ExpenseAppTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    AnalysisProfileEditor(state,vm::updateDraft,vm::saveProfile,vm::testConnection)
                }
            } }
            compose.runOnIdle { vm.editProfile("profile"); vm.updateDraft(vm.state.value.draft.copy(protocol=ApiProtocol.ANTHROPIC_MESSAGES,authScheme=ApiAuthScheme.X_API_KEY)) }
            compose.onNodeWithTag("analysis-key").performScrollTo().performTextInput("tested-replacement")
            compose.onNodeWithText("测试连接与工具").performScrollTo().assertIsDisplayed().performClick(); compose.waitForIdle()
            assertEquals(1,probes); assertEquals(0,ports.saves)
            assertEquals("•".repeat("tested-replacement".length),compose.onNodeWithTag("analysis-key").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            assertFalse(vm.state.value.toString().contains("tested-replacement"))
            compose.onNodeWithTag("analysis-save-profile").performScrollTo().assertIsDisplayed().performClick(); compose.waitForIdle()
            assertEquals(1,ports.saves)
            assertEquals("tested-replacement",ports.savedKey)
            assertEquals("",compose.onNodeWithTag("analysis-key").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        } finally { compose.runOnIdle { store.clear() } }
    }
    @Test fun keyIsMaskedDroppedOnRecreationAndClearedAfterOperation() {
        val restore=StateRestorationTester(compose)
        var state by mutableStateOf(AnalysisSettingsUiState(draft=ProfileDraft(id="profile",apiRoot="https://example.test/v1"),
            settings=SettingsState.Ready(AnalysisSettings(listOf(modelProfile()),"profile","",false),1,setOf("profile"))))
        var submitted:String?=null
        restore.setContent { ExpenseAppTheme { AnalysisProfileEditor(state,{}, {submitted=it}, {}) } }
        compose.onNodeWithText("API Key 已保存；留空保留").assertExists()
        compose.onNodeWithText("测试会消耗少量 API 额度，具体费用由服务商决定。").assertExists()
        val key=compose.onNodeWithTag("analysis-key")
        key.performTextInput("temporary-secret")
        key.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        compose.onNodeWithTag("analysis-save-profile").performClick()
        assertEquals("temporary-secret",submitted)
        compose.runOnIdle { state=state.copy(keyEpoch=state.keyEpoch+1) }
        key.assertTextContains("")
        key.performTextInput("not-restorable")
        restore.emulateSavedInstanceStateRestore()
        assertEquals("",key.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }
    @Test fun promptCanBePreviewedAndResetToTheProductDefault() {
        var prompt by mutableStateOf("custom preference")
        compose.setContent { ExpenseAppTheme { AnalysisPromptEditor(prompt,true,{prompt=it},{},{prompt=PromptDefaults.USER_PROMPT}) } }
        compose.onNodeWithText("预览").performClick()
        compose.onNodeWithText("变量在新会话开始时替换",substring=true).assertExists()
        compose.onNodeWithText("关闭预览").performClick()
        compose.onNodeWithText("恢复默认").performClick()
        compose.runOnIdle { assertEquals(PromptDefaults.USER_PROMPT,prompt) }
    }
    @Test fun profilesExposeSavedStatusAndSelectionWithoutKeyContents() {
        val other=modelProfile().copy(id="second",displayName="备用模型")
        val state=AnalysisSettingsUiState(settings=SettingsState.Ready(AnalysisSettings(listOf(modelProfile(),other),"profile","",false),1,setOf("profile")))
        var selected:String?=null
        compose.setContent { ExpenseAppTheme { AnalysisSettingsPanel(state,{}, {}, {}, {}, {selected=it},{},{},{},{},{},{},{},{}) } }
        compose.onNodeWithText("API Key：已保存（不显示原文）").assertExists()
        compose.onNodeWithText("使用此配置").performScrollTo().performClick()
        assertEquals("second",selected)
    }
    @Test fun unconfiguredScreenOffersSettingsAndCannotSend() {
        var settings=0
        compose.setContent { ExpenseAppTheme { AnalysisScreen(AnalysisUiState(grant=GrantDraft("2026-10-01","2026-10-22")),
            onSettings={settings++},onConsent={},onGrant={},onStart={},onSend={false},onStop={},onExit={},onClear={}) } }
        compose.onNodeWithText("配置模型与 API Key").performClick()
        assertEquals(1,settings)
        compose.onNodeWithTag("analysis-send").assertIsNotEnabled()
        compose.onNodeWithText("仅汇总（默认）").assertExists()
        compose.onNodeWithTag("analysis-notes").assertIsOff()
        compose.onNodeWithText("示例：本月比上月同期多花在哪里？").assertExists()
    }
}
