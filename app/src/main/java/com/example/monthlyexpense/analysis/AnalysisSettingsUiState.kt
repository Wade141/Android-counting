package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.prompt.api.PromptDefaults
import java.util.UUID

internal data class ProfileDraft(val id:String=UUID.randomUUID().toString(),val name:String="",
    val protocol:ApiProtocol=ApiProtocol.RESPONSES,val apiRoot:String="",val modelId:String="",
    val authScheme:ApiAuthScheme=ApiAuthScheme.BEARER,val apiPath:String="") {
    fun profile()=ModelProfile(id,name,protocol,apiRoot,modelId,0,authScheme,apiPath.takeUnless { it == protocol.defaultPath })
}
internal data class AnalysisSettingsUiState(val settings:SettingsState=SettingsState.Loading,val draft:ProfileDraft=ProfileDraft(),
    val prompt:String=PromptDefaults.USER_PROMPT,val busy:Boolean=false,val keyEpoch:Long=0,val message:String?=null,
    val presets:List<ProviderPresetDefinition> = emptyList()) {
    val hasKey get():Boolean {
        val saved=settings as? SettingsState.Ready ?: return false
        return draft.id in saved.savedCredentialProfileIds && saved.settings.profiles.any {
            it.id==draft.id && it.apiRoot.trimEnd('/')==draft.apiRoot.trimEnd('/')
        }
    }
}
