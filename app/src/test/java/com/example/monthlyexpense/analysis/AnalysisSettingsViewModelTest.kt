package com.example.monthlyexpense.analysis

import androidx.lifecycle.ViewModelStore
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.settings.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisSettingsViewModelTest {
    @Test fun injectedPresetStartsSeparateDraftWithoutSaving() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSettingsPorts(); var probes=0
        val catalog=object:ProviderPresetCatalog {
            override fun list()=listOf(ProviderPresetDefinition("gateway","Gateway","https://gateway.test/v1",ApiProtocol.ANTHROPIC_MESSAGES,ApiAuthScheme.BEARER))
        }
        val vm=AnalysisSettingsViewModel(ports,ports,ports,object:ModelProbe {
            override suspend fun test(profile:ModelProfile,candidateKey:String?):ProbeResult { probes++; return ProbeResult.Unsupported }
        },StandardTestDispatcher(testScheduler),catalog)
        val store=ViewModelStore().apply { put("settings",vm) }
        try {
            runCurrent(); vm.editProfile("profile")
            val before=vm.state.value; vm.applyPreset("unknown"); assertEquals(before,vm.state.value)
            vm.applyPreset("gateway")
            assertEquals("provider-gateway",vm.state.value.draft.id)
            assertEquals("https://gateway.test/v1",vm.state.value.draft.apiRoot)
            assertEquals(ApiProtocol.ANTHROPIC_MESSAGES,vm.state.value.draft.protocol)
            assertEquals(ApiAuthScheme.BEARER,vm.state.value.draft.authScheme)
            assertTrue(vm.state.value.keyEpoch>before.keyEpoch)
            assertEquals(0,probes); assertEquals(0,ports.saves)
            vm.updateDraft(vm.state.value.draft.copy(apiPath="/messages",modelId="model"))
            vm.saveProfile(null); runCurrent(); assertEquals(0,ports.saves)
            vm.saveProfile("replacement"); runCurrent()
            assertEquals(ApiProtocol.ANTHROPIC_MESSAGES,ports.savedProfile!!.protocol)
            assertEquals(1,ports.saves); assertFalse(vm.state.value.toString().contains("replacement"))
        } finally { store.clear(); Dispatchers.resetMain() }
    }
    @Test fun editingEverySavedProtocolPreservesFieldsAndAllowsKeepingExistingKey() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSettingsPorts()
        val profiles=ApiProtocol.entries.map { modelProfile(it).copy(id=it.name,
            authScheme=if(it==ApiProtocol.ANTHROPIC_MESSAGES) ApiAuthScheme.X_API_KEY else ApiAuthScheme.BEARER) }
        ports.state.value=SettingsState.Ready(AnalysisSettings(profiles,profiles.first().id,"",true),1,profiles.map { it.id }.toSet())
        val vm=AnalysisSettingsViewModel(ports,ports,ports,object:ModelProbe {
            override suspend fun test(profile:ModelProfile,candidateKey:String?)=ProbeResult.Unsupported
        },StandardTestDispatcher(testScheduler),StaticProviderPresetCatalog())
        val store=ViewModelStore().apply { put("settings",vm) }
        try {
            runCurrent()
            for(profile in profiles) {
                vm.editProfile(profile.id)
                assertEquals(profile.copy(revision=0),vm.state.value.draft.profile())
                vm.saveProfile(null); runCurrent()
                assertEquals(profile.copy(revision=0),ports.savedProfile); assertNull(ports.savedKey)
            }
            assertEquals(3,ports.saves)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
    @Test fun foregroundDuringCancelledLoadCleanupRetriesAfterRelease() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSettingsPorts().apply { state.value=SettingsState.Loading }
        val release=CompletableDeferred<Unit>(); var loads=0
        val loader=object:SettingsLoader { override suspend fun initialize() {
            loads++
            if(loads==1) try { awaitCancellation() } finally { withContext(NonCancellable) { release.await() } }
            ports.state.value=SettingsState.Ready(AnalysisSettings(emptyList(),null,"",false),1,emptySet())
        } }
        val vm=AnalysisSettingsViewModel(ports,ports,loader,object:ModelProbe {
            override suspend fun test(profile:ModelProfile,candidateKey:String?)=error("No probe allowed")
        },StandardTestDispatcher(testScheduler),StaticProviderPresetCatalog())
        val store=ViewModelStore().apply { put("settings",vm) }
        try {
            runCurrent(); vm.onBackground(); runCurrent(); vm.onForeground(); runCurrent()
            assertEquals(1,loads); release.complete(Unit); runCurrent()
            assertEquals(2,loads); assertTrue(vm.state.value.settings is SettingsState.Ready)
        } finally { release.complete(Unit); store.clear(); runCurrent(); Dispatchers.resetMain() }
    }
    @Test fun failedClearRetainsEditableDraftAndReportsFailure() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSettingsPorts().apply { clearResult=SettingsSaveResult.StorageFailed }
        val vm=AnalysisSettingsViewModel(ports,ports,ports,object:ModelProbe {
            override suspend fun test(profile:ModelProfile,candidateKey:String?)=ProbeResult.Unsupported
        },StandardTestDispatcher(testScheduler),StaticProviderPresetCatalog())
        val store=ViewModelStore().apply { put("settings",vm) }
        try {
            runCurrent(); vm.editProfile("profile"); vm.editPrompt("unsaved preference")
            vm.clearAll(); runCurrent()
            assertEquals("unsaved preference",vm.state.value.prompt)
            assertEquals("profile",vm.state.value.draft.id)
            assertTrue(vm.state.value.message!!.contains("失败"))
            ports.clearResult=SettingsSaveResult.Saved; vm.clearAll(); runCurrent()
            assertEquals(com.example.monthlyexpense.analysis.prompt.api.PromptDefaults.USER_PROMPT,vm.state.value.prompt)
            assertNotEquals("profile",vm.state.value.draft.id)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
    @Test fun cancellingProbeMustFinishCleanupBeforeAnotherOperationStarts() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSettingsPorts(); val release=CompletableDeferred<Unit>(); var calls=0
        val probe=object:ModelProbe { override suspend fun test(profile:ModelProfile,candidateKey:String?):ProbeResult {
            calls++; try { awaitCancellation() } finally { withContext(NonCancellable) { release.await() } }
        } }
        val vm=AnalysisSettingsViewModel(ports,ports,ports,probe,StandardTestDispatcher(testScheduler),StaticProviderPresetCatalog())
        val store=ViewModelStore().apply { put("settings",vm) }
        try {
            runCurrent(); vm.editProfile("profile"); vm.testConnection("candidate"); runCurrent()
            vm.onBackground(); runCurrent(); vm.testConnection("second"); runCurrent()
            assertEquals("A cancelling operation still owns its resources",1,calls)
            assertTrue(vm.state.value.busy)
            release.complete(Unit); runCurrent(); assertFalse(vm.state.value.busy)
            vm.testConnection("after cleanup"); runCurrent(); assertEquals(2,calls)
        } finally { release.complete(Unit); store.clear(); runCurrent(); Dispatchers.resetMain() }
    }
    @Test fun interruptedInitialLoadRetriesOnForegroundWithoutAnyProbe() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSettingsPorts().apply { state.value=SettingsState.Loading }
        var loads=0; var probes=0
        val loader=object:SettingsLoader { override suspend fun initialize() {
            loads++; if(loads==1) awaitCancellation()
            ports.state.value=SettingsState.Ready(AnalysisSettings(emptyList(),null,"",false),1,emptySet())
        } }
        val vm=AnalysisSettingsViewModel(ports,ports,loader,object:ModelProbe {
            override suspend fun test(profile:ModelProfile,candidateKey:String?):ProbeResult { probes++; return ProbeResult.Unsupported }
        },StandardTestDispatcher(testScheduler),StaticProviderPresetCatalog())
        val store=ViewModelStore().apply { put("settings",vm) }
        try {
            runCurrent(); vm.onBackground(); runCurrent(); vm.onForeground(); runCurrent()
            assertEquals(2,loads); assertTrue(vm.state.value.settings is SettingsState.Ready); assertEquals(0,probes)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
    @Test fun failedCandidateProbeCannotSaveAndKeyNeverEntersUiState() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSettingsPorts(); var candidate:String?=null
        val probe=object:ModelProbe { override suspend fun test(profile:ModelProfile,candidateKey:String?):ProbeResult {
            candidate=candidateKey; return ProbeResult.Failed(ModelErrorCode.AUTHENTICATION)
        } }
        val vm=AnalysisSettingsViewModel(ports,ports,ports,probe,StandardTestDispatcher(testScheduler),StaticProviderPresetCatalog())
        val store=ViewModelStore().apply { put("settings",vm) }
        try {
            runCurrent(); vm.editProfile("profile"); vm.testConnection("candidate-secret"); runCurrent()
            assertEquals("candidate-secret",candidate); assertEquals(0,ports.saves)
            assertFalse(vm.state.value.toString().contains("candidate-secret"))
            assertNotNull(vm.state.value.message)
            vm.saveProfile("new-secret"); runCurrent()
            assertEquals(1,ports.saves); assertEquals("new-secret",ports.savedKey)
            assertFalse(vm.state.value.toString().contains("new-secret"))
            assertTrue(vm.state.value.keyEpoch>0)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
    @Test fun explicitBackgroundCancelsProbeAndChangingAddressRequiresANewKey() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val ports=UiSettingsPorts(); var calls=0; var cancelled=false
        val probe=object:ModelProbe { override suspend fun test(profile:ModelProfile,candidateKey:String?):ProbeResult {
            calls++; try { awaitCancellation() } finally { cancelled=true }
        } }
        val vm=AnalysisSettingsViewModel(ports,ports,ports,probe,StandardTestDispatcher(testScheduler),StaticProviderPresetCatalog())
        val store=ViewModelStore().apply { put("settings",vm) }
        try {
            runCurrent(); vm.editProfile("profile")
            vm.updateDraft(vm.state.value.draft.copy(apiRoot="https://different.test"))
            vm.testConnection(null); runCurrent(); assertEquals(0,calls)
            vm.testConnection("candidate"); runCurrent(); vm.onBackground(); runCurrent()
            assertTrue(cancelled); assertFalse(vm.state.value.busy); assertEquals(0,ports.saves)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
}
internal class UiSettingsPorts : SettingsReadPort,SettingsCommands,SettingsLoader {
    override val state=MutableStateFlow<SettingsState>(SettingsState.Ready(AnalysisSettings(listOf(modelProfile()),"profile","preference",true),1,setOf("profile")))
    var saves=0; var savedKey:String?=null; var savedProfile:ModelProfile?=null
    var clearResult:SettingsSaveResult=SettingsSaveResult.Saved
    override suspend fun selected()=SelectedAnalysisSettings(modelProfile(),"preference",1)
    override suspend fun initialize() { }
    override suspend fun saveProfile(profile:ModelProfile,replacementKey:String?):SettingsSaveResult { saves++; savedKey=replacementKey; savedProfile=profile; return SettingsSaveResult.Saved }
    override suspend fun activateProfile(id:String)=SettingsSaveResult.Saved
    override suspend fun removeProfile(id:String)=SettingsSaveResult.Saved
    override suspend fun savePrompt(text:String)=SettingsSaveResult.Saved
    override suspend fun setEnabled(enabled:Boolean)=SettingsSaveResult.Saved
    override suspend fun clearAll()=clearResult
}
