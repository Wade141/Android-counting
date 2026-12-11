package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.domain.SessionPromptContext
import com.example.monthlyexpense.analysis.prompt.api.*
import com.example.monthlyexpense.analysis.security.api.*
import com.example.monthlyexpense.analysis.settings.*
import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.settings.spi.*
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import com.example.monthlyexpense.analysis.session.*
import com.example.monthlyexpense.analysis.session.api.*
import com.example.monthlyexpense.analysis.runtime.api.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.tools.api.ToolSession
import com.example.monthlyexpense.analysis.domain.DataGrant
import org.junit.Assert.*
import org.junit.Test

class AnalysisSettingsControllerTest {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun protocolAndAuthenticationEditsRevokeRunningSessionWithoutReplacingKey() = runTest {
        for((protocol,auth) in listOf(ApiProtocol.ANTHROPIC_MESSAGES to ApiAuthScheme.X_API_KEY,
            ApiProtocol.ANTHROPIC_MESSAGES to ApiAuthScheme.BEARER,ApiProtocol.CHAT_COMPLETIONS to ApiAuthScheme.BEARER)) {
            val initial=if(protocol==ApiProtocol.ANTHROPIC_MESSAGES && auth==ApiAuthScheme.BEARER)
                profile().copy(protocol=protocol,authScheme=ApiAuthScheme.X_API_KEY) else profile()
            controller.saveProfile(initial,"retained-secret"); controller.activateProfile("p"); controller.setEnabled(true)
            val before=ready().revision
            val model=ScriptModel { kotlinx.coroutines.awaitCancellation() }; val tools=CountingTools()
            val session=AnalysisSessionController(SessionPreparer { _,_->prepared(model,tools) },TestGuard(),controller,
                object:AgentRunner {
                    override fun run(request:AgentRunRequest,model:CloudModelSession,tools:ToolSession)=kotlinx.coroutines.flow.flow<AgentEvent> {
                        model.generate(listOf(ModelInput.User(request.question)))
                    }
                })
            session.activate(backgroundScope); session.startNewSession(DataGrant(QueryFixtures.range,false,false)); session.send("pending"); runCurrent()
            assertEquals(SettingsSaveResult.Saved,controller.saveProfile(profile().copy(protocol=protocol,authScheme=auth),null)); runCurrent()
            assertTrue(ready().revision>before); assertEquals("retained-secret",credentials.keys["p"])
            assertEquals(AnalysisSessionStatus.DataChanged,session.state.value.status)
            assertEquals(1,model.closed); assertEquals(1,tools.closed); assertTrue(session.state.value.messages.isEmpty())
            assertTrue(session.send("blocked") is SessionCommandResult.Rejected)
            session.close()
        }
    }
    private val persistence = FakeSettingsPersistence()
    private val credentials = FakeCredentials()
    private val prompt = FakePromptComposer()
    private val controller = AnalysisSettingsController(persistence, credentials, credentials, prompt, FakeTransaction())
    private fun profile(id: String = "p", root: String = "https://api.example.com/v1/") =
        ModelProfile(id, "Demo", ApiProtocol.RESPONSES, root, "model", 99)
    private fun ready() = controller.state.value as SettingsState.Ready
    @Test fun lazyLoadAndSelected_areConsistent_andDisabledReturnsNull() = runTest {
        assertEquals(SettingsState.Loading, controller.state.value)
        assertEquals(0, persistence.loads)
        assertNull(controller.selected())
        assertEquals(SettingsSaveResult.Saved, controller.saveProfile(profile(), "key"))
        controller.activateProfile("p")
        controller.savePrompt("new prompt")
        controller.setEnabled(true)
        val selected = controller.selected()!!
        assertEquals("new prompt", selected.userPrompt)
        assertEquals(ready().settings.profiles.single(), selected.profile)
        assertEquals(ready().revision, selected.revision)
        assertEquals("https://api.example.com/v1", selected.profile.apiRoot)
        assertEquals(1, selected.profile.revision)
        assertEquals(setOf("p"), ready().savedCredentialProfileIds)
        assertFalse(ready().toString().contains("key"))
    }
    @Test fun profileKeyPromptAndSwitch_changesPublishRevisions() = runTest {
        controller.saveProfile(profile(), "secret"); controller.activateProfile("p"); controller.setEnabled(true)
        val old = ready().revision
        controller.saveProfile(profile().copy(modelId = "different"), null)
        assertEquals(2, ready().settings.profiles.single().revision)
        assertTrue(ready().revision > old)
        val beforeKey = ready().revision
        controller.saveProfile(profile().copy(modelId = "different"), "rotated")
        assertTrue(ready().revision > beforeKey)
        controller.saveProfile(profile("q"), "q-secret")
        val beforeSwitch = ready().revision
        controller.activateProfile("q")
        assertTrue(ready().revision > beforeSwitch)
        val beforePrompt = ready().revision
        controller.savePrompt("changed")
        assertTrue(ready().revision > beforePrompt)
    }
    @Test fun invalidKeyAndOriginChange_preserveViableConfiguration() = runTest {
        controller.saveProfile(profile(), "old")
        val previous = ready()
        for (key in listOf("", " ", "bad\rkey")) {
            assertEquals(SettingsSaveResult.Invalid(SettingsErrorCode.KEY_REQUIRED), controller.saveProfile(profile(), key))
        }
        assertEquals(SettingsSaveResult.Invalid(SettingsErrorCode.KEY_REQUIRED),
            controller.saveProfile(profile(root = "https://elsewhere.example/v1"), null))
        assertEquals(previous, ready())
        assertEquals("old", credentials.keys["p"])
    }
    @Test fun addressesAreValidatedBeforeCredentialWrites_andPresetsChooseProtocol() = runTest {
        for (root in listOf("http://example.com", "https://u:p@example.com", "https://example.com?q=1",
            "https://example.com#f", "https://example.com/v1/responses", "https://example.com/v1/chat/completions")) {
            assertEquals(SettingsSaveResult.Invalid(SettingsErrorCode.INVALID_PROFILE), controller.saveProfile(profile(root = root), "secret"))
        }
        assertTrue(credentials.keys.isEmpty())
        controller.saveProfile(profile().copy(protocol = ApiProtocol.CHAT_COMPLETIONS), "secret")
        assertEquals(ApiProtocol.CHAT_COMPLETIONS, ready().settings.profiles.single().protocol)
        controller.saveProfile(profile().copy(protocol = ApiProtocol.RESPONSES), null)
        assertEquals(ApiProtocol.RESPONSES, ready().settings.profiles.single().protocol)
    }
    @Test fun storageFailuresDoNotPublishSuccess_andLoadFailureIsNotNull() = runTest {
        controller.initialize()
        val previous = ready()
        persistence.failSave = true
        assertEquals(SettingsSaveResult.StorageFailed, controller.saveProfile(profile(), "secret"))
        assertEquals(previous, ready())
        persistence.failLoad = true
        val broken = AnalysisSettingsController(persistence, credentials, credentials, prompt, FakeTransaction())
        try { broken.selected(); fail() } catch (e: SettingsReadException) { assertEquals(SettingsErrorCode.STORAGE_ERROR, e.code) }
        assertTrue(broken.state.value is SettingsState.Failed)
    }
    @Test fun usesPromptInterface_andRemovesKeys_andClearsDisabled() = runTest {
        controller.saveProfile(profile(), "secret")
        prompt.valid = false
        assertEquals(SettingsSaveResult.Invalid(SettingsErrorCode.INVALID_PROMPT), controller.savePrompt("refused"))
        prompt.valid = true
        controller.activateProfile("p"); controller.setEnabled(true)
        controller.removeProfile("p")
        assertTrue(credentials.keys.isEmpty()); assertNull(controller.selected())
        controller.saveProfile(profile("q"), "secret")
        controller.clearAll()
        assertTrue(credentials.keys.isEmpty()); assertTrue(ready().settings.profiles.isEmpty()); assertFalse(ready().settings.enabled)
    }
    @Test fun cancellationIsNotStorageFailure() = runTest {
        controller.initialize()
        persistence.cancelSave = true
        try { controller.savePrompt("new"); fail() } catch (_: kotlinx.coroutines.CancellationException) { }
    }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun removingTheCredentialProfileCancelsTheActiveAgentAndClearsDisplay() = runTest {
        controller.saveProfile(profile(),"synthetic-key")
        controller.activateProfile("p"); controller.setEnabled(true)
        val model=ScriptModel { kotlinx.coroutines.awaitCancellation() }; val tools=CountingTools()
        val session=AnalysisSessionController(
            SessionPreparer { _,_->prepared(model,tools) },TestGuard(),controller,
            object:AgentRunner {
                override fun run(request:AgentRunRequest,model:CloudModelSession,tools:ToolSession)=
                    kotlinx.coroutines.flow.flow<AgentEvent> {
                        model.generate(listOf(ModelInput.User(request.question)))
                    }
            })
        session.activate(backgroundScope)
        session.startNewSession(DataGrant(QueryFixtures.range,false,false))
        session.send("pending"); runCurrent()
        controller.removeProfile("p"); runCurrent()
        assertTrue(credentials.keys.isEmpty()); assertTrue(session.state.value.messages.isEmpty())
        assertEquals(AnalysisSessionStatus.DataChanged,session.state.value.status)
        assertEquals(1,model.closed); assertEquals(1,tools.closed)
        session.close()
    }
    private class FakeSettingsPersistence : SettingsPersistence {
        var settings = AnalysisSettings(emptyList(), null, "", false)
        var loads = 0; var failLoad = false; var failSave = false; var cancelSave = false
        override suspend fun load(): AnalysisSettings { loads++; if (failLoad) throw IllegalStateException(); return settings }
        override suspend fun save(settings: AnalysisSettings) {
            if (cancelSave) throw kotlinx.coroutines.CancellationException()
            if (failSave) throw IllegalStateException()
            this.settings = settings
        }
    }
    private class FakeCredentials : CredentialWriter, CredentialMetadata {
        val keys = mutableMapOf<String, String>()
        override suspend fun put(profileId: String, origin: String, key: String) { keys[profileId] = key }
        override suspend fun remove(profileId: String) { keys.remove(profileId) }
        override suspend fun clear() { keys.clear() }
        override suspend fun savedProfileIds() = keys.keys.toSet()
    }
    private class FakePromptComposer : PromptComposer {
        var valid = true
        override fun validateUserPrompt(text: String) = if (valid) PromptValidation.Valid else PromptValidation.Invalid
        override fun build(context: SessionPromptContext, userPrompt: String) = error("Settings must not build prompts")
    }
    private class FakeTransaction : SettingsTransaction {
        override suspend fun <T> commit(action: suspend () -> T): T = action()
        override suspend fun <T> reset(action: suspend () -> T): T = action()
    }
}
