package com.example.monthlyexpense.analysis

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.monthlyexpense.analysis.domain.DataGrant
import com.example.monthlyexpense.analysis.session.api.*
import com.example.monthlyexpense.analysis.settings.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.Clock
import java.time.LocalDate

/** UI input and derived projection only; session owns every conversation/evidence list. */
internal class AnalysisViewModel(private val sessions:AnalysisSessionStatePort,private val commands:AnalysisSessionCommands,
    private val lifecycle:AnalysisSessionLifecycle,private val settings:SettingsReadPort,
    private val io:CoroutineDispatcher,private val clock:Clock) : ViewModel() {
    private data class Inputs(val grant:GrantDraft,val consentRevision:Long?=null,val authorizedRevision:Long?=null,
        val authorizedGrant:DataGrant?=null,val preparing:Boolean=false,val message:String?=null)
    private val today get()=LocalDate.now(clock)
    private val input=MutableStateFlow(Inputs(GrantDraft(today.withDayOfMonth(1).minusMonths(11).toString(),today.toString())))
    private var preparation:Job?=null
    val state:StateFlow<AnalysisUiState> = combine(sessions.state,settings.state,input) { session,settingsState,form ->
        val ready=settingsState as? SettingsState.Ready
        val profile=ready?.settings?.profiles?.find { it.id==ready.settings.activeProfileId }
        val authorized=ready!=null && form.authorizedRevision==ready.revision && form.authorizedGrant==form.grant.grant(today)
        AnalysisUiState(session,form.grant,profile,profile?.id in ready?.savedCredentialProfileIds.orEmpty(),ready?.settings?.enabled==true,
            ready!=null && form.consentRevision==ready.revision,authorized,form.preparing,form.message)
    }.stateIn(viewModelScope,SharingStarted.Eagerly,AnalysisUiState(grant=input.value.grant))
    // Preserve the ViewModel parent Job, but run controller-owned preparation/model/tool jobs on IO.
    init { lifecycle.activate(CoroutineScope(viewModelScope.coroutineContext + io)) }
    fun updateGrant(grant:GrantDraft) {
        preparation?.cancel(); commands.cancel()
        input.value=Inputs(grant.copy(allowNotes=grant.allowDetails && grant.allowNotes))
    }
    fun setConsent(checked:Boolean) {
        val revision=(settings.state.value as? SettingsState.Ready)?.revision
        if (!checked) {
            preparation?.cancel(); commands.cancel()
            input.value=input.value.copy(consentRevision=null,authorizedRevision=null,authorizedGrant=null)
        } else input.value=input.value.copy(consentRevision=revision)
    }
    fun startNewSession() {
        if(preparation!=null) return
        val ready=settings.state.value as? SettingsState.Ready ?: return
        val draft=input.value
        val grant=draft.grant.grant(today)
        if(grant==null || draft.consentRevision!=ready.revision) {
            input.value=draft.copy(message="请检查日期范围并确认数据授权"); return
        }
        input.value=draft.copy(preparing=true,authorizedRevision=null,message=null)
        val pending=viewModelScope.launch(start=CoroutineStart.LAZY) {
            try {
                val result=withContext(io) { commands.startNewSession(grant) }
                if(result==SessionCommandResult.Accepted && (settings.state.value as? SettingsState.Ready)?.revision==ready.revision)
                    input.value=input.value.copy(authorizedRevision=ready.revision,authorizedGrant=grant)
                else input.value=input.value.copy(message="无法开启会话，请检查配置或等待任务清理后重试")
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { input.value=input.value.copy(message="无法开启会话，请检查设置后重试") }
        }
        preparation=pending
        pending.invokeOnCompletion {
            if(preparation===pending) { preparation=null; input.value=input.value.copy(preparing=false) }
        }
        pending.start()
    }
    fun send(question:String):Boolean {
        val ready=settings.state.value as? SettingsState.Ready ?: return false
        val form=input.value
        if(form.consentRevision!=ready.revision || form.authorizedRevision!=ready.revision || form.authorizedGrant!=form.grant.grant(today) || !state.value.canSend) return false
        val accepted=commands.send(question)==SessionCommandResult.Accepted
        if(!accepted) input.value=form.copy(message="未发送：请检查问题长度、会话状态或刷新数据")
        return accepted
    }
    fun stop() { preparation?.cancel(); commands.cancel() }
    fun clearSession() {
        preparation?.cancel(); commands.clearSession()
        input.value=Inputs(input.value.grant)
    }
    fun onHostStopped(changingConfigurations:Boolean) { if(!changingConfigurations) { preparation?.cancel(); lifecycle.onBackground() } }
    override fun onCleared() { preparation?.cancel(); lifecycle.close() }
}
