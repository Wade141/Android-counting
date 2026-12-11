package com.example.monthlyexpense.analysis

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.monthlyexpense.analysis.prompt.api.PromptDefaults
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.settings.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Credentials are operation arguments only. Draft/state/SavedState never contain a key. */
internal class AnalysisSettingsViewModel(private val read:SettingsReadPort,private val commands:SettingsCommands,
    private val loader:SettingsLoader,private val probe:ModelProbe,private val io:CoroutineDispatcher,
    catalog:ProviderPresetCatalog) : ViewModel() {
    private val mutable=MutableStateFlow(AnalysisSettingsUiState(presets=catalog.list().toList()))
    val state=mutable.asStateFlow()
    private var work:Job?=null; private var promptLoaded=false
    private var foreground=true; private var loadAfterCleanup=false
    init {
        viewModelScope.launch {
            read.state.collect { saved ->
                val prompt=if(!promptLoaded && saved is SettingsState.Ready) { promptLoaded=true; saved.settings.userPrompt } else mutable.value.prompt
                mutable.value=mutable.value.copy(settings=saved,prompt=prompt)
            }
        }
        perform { loader.initialize(); null }
    }
    fun updateDraft(draft:ProfileDraft) {
        if(state.value.busy) return
        val effective = if (draft.id == "provider-openai" && draft.apiPath == ApiProtocol.CHAT_COMPLETIONS.defaultPath)
            draft.copy(protocol=ApiProtocol.CHAT_COMPLETIONS)
        else if (draft.id == "provider-openai") draft.copy(protocol=ApiProtocol.RESPONSES) else draft
        val clear=draft.id!=state.value.draft.id || draft.apiRoot!=state.value.draft.apiRoot
        mutable.value=state.value.copy(draft=effective,keyEpoch=state.value.keyEpoch+if(clear) 1 else 0,message=null)
    }
    fun editProfile(id:String) {
        val profile=(read.state.value as? SettingsState.Ready)?.settings?.profiles?.find { it.id==id } ?: return
        updateDraft(ProfileDraft(profile.id,profile.displayName,profile.protocol,profile.apiRoot,profile.modelId,profile.authScheme,profile.apiPath ?: profile.protocol.defaultPath))
    }
    fun applyPreset(id:String) {
        val preset=state.value.presets.find { it.id==id } ?: return
        val profileId = "provider-${preset.id}"
        if ((read.state.value as? SettingsState.Ready)?.settings?.profiles?.any { it.id == profileId } == true) {
            editProfile(profileId)
        } else {
            updateDraft(ProfileDraft(id=profileId,name=preset.label,apiRoot=preset.apiRoot,protocol=preset.protocol,authScheme=preset.authScheme))
        }
    }
    fun newProfile() { updateDraft(ProfileDraft()) }
    private fun needsNewKey():Boolean {
        val saved=read.state.value as? SettingsState.Ready ?: return true
        val old=saved.settings.profiles.find { it.id==state.value.draft.id }
        return old==null || old.id !in saved.savedCredentialProfileIds || old.apiRoot.trimEnd('/')!=state.value.draft.apiRoot.trimEnd('/')
    }
    fun saveProfile(key:String?) {
        if(needsNewKey() && key.isNullOrBlank()) { mutable.value=state.value.copy(message="新配置或地址变化后请重新输入 API Key"); return }
        val profile=validatedDraft() ?: return
        perform(clearKey=true) { message(commands.saveProfile(profile,key)) }
    }
    fun testConnection(key:String?) {
        if(needsNewKey() && key.isNullOrBlank()) { mutable.value=state.value.copy(message="测试新地址需要重新输入 API Key"); return }
        val profile=validatedDraft() ?: return
        // Probe does not consume the password input: the user may explicitly save it next.
        perform {
            when(probe.test(profile,key)) {
                ProbeResult.Supported -> "连接与工具调用测试通过（仅合成数据）"
                ProbeResult.Unsupported -> "服务未通过工具调用能力测试"
                is ProbeResult.Failed -> "连接测试失败，请检查地址、模型、Key 或网络"
            }
        }
    }
    private fun validatedDraft():ModelProfile? {
        val draft = state.value.draft
        val error = when {
            draft.id == "provider-openai" && draft.apiPath !in listOf("/responses", "/chat/completions") ->
                "OpenAI 的 API 路径请填写 /responses 或 /chat/completions"
            !validApiPath(draft.apiPath) -> "请填写以 / 开头的 API 路径，例如 /chat/completions"
            else -> return draft.profile()
        }
        mutable.value = state.value.copy(message=error)
        return null
    }
    fun activate(id:String) { perform { message(commands.activateProfile(id)) } }
    fun remove(id:String) { perform(clearKey=true) { message(commands.removeProfile(id)) } }
    fun setEnabled(enabled:Boolean) { perform { message(commands.setEnabled(enabled)) } }
    fun editPrompt(text:String) { if(!state.value.busy) mutable.value=state.value.copy(prompt=text,message=null) }
    fun resetPrompt() { editPrompt(PromptDefaults.USER_PROMPT) }
    fun savePrompt() { val text=state.value.prompt; perform { message(commands.savePrompt(text)) } }
    fun clearAll() {
        var cleared=false
        perform(clearKey=true,after={ if(cleared) mutable.value=state.value.copy(draft=ProfileDraft(),prompt=PromptDefaults.USER_PROMPT) }) {
            val result=commands.clearAll(); cleared=result==SettingsSaveResult.Saved; message(result)
        }
    }
    fun onBackground() {
        foreground=false; loadAfterCleanup=false
        work?.cancel(); mutable.value=state.value.copy(keyEpoch=state.value.keyEpoch+1)
    }
    fun onForeground() {
        foreground=true
        if(read.state.value==SettingsState.Loading && viewModelScope.isActive) {
            if(work!=null) loadAfterCleanup=true else perform { loader.initialize(); null }
        }
    }
    private fun perform(clearKey:Boolean=false,after:()->Unit={},action:suspend ()->String?) {
        // A cancelled Job still owns IO until its cleanup completes.
        if(work!=null) return
        mutable.value=state.value.copy(busy=true,message=null)
        val pending=viewModelScope.launch(start=CoroutineStart.LAZY) {
            try { val message=withContext(io) { action() }; mutable.value=state.value.copy(message=message); after() }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { mutable.value=state.value.copy(message="操作失败，未确认保存成功") }
        }
        work=pending
        pending.invokeOnCompletion {
            if(work===pending) {
                work=null; mutable.value=state.value.copy(busy=false,keyEpoch=state.value.keyEpoch+if(clearKey) 1 else 0)
                val retry=loadAfterCleanup && foreground
                loadAfterCleanup=false
                if(retry) onForeground()
            }
        }
        pending.start()
    }
    private fun message(result:SettingsSaveResult)=when(result) {
        SettingsSaveResult.Saved -> "已保存；配置变更在新会话生效"
        is SettingsSaveResult.Invalid -> "请检查必填项、HTTPS 地址、Key 和文本长度"
        SettingsSaveResult.StorageFailed -> "保存失败，请检查存储后重试"
    }
}
