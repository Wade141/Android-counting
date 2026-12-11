package com.example.monthlyexpense.analysis.session

import com.example.monthlyexpense.analysis.data.api.*
import com.example.monthlyexpense.analysis.domain.DataGrant
import com.example.monthlyexpense.analysis.runtime.api.*
import com.example.monthlyexpense.analysis.session.api.*
import com.example.monthlyexpense.analysis.settings.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

/** Resource/lifecycle owner. Construction does not read, subscribe, launch or create model sessions. */
internal class AnalysisSessionController(private val preparer: SessionPreparer, private val guard: SessionGuard,
    private val settings: SettingsReadPort, private val runner: AgentRunner) : AnalysisSessionStatePort, AnalysisSessionCommands, AnalysisSessionLifecycle {
    private val lock=Any()
    private val mutableState=MutableStateFlow(AnalysisSessionState())
    override val state: StateFlow<AnalysisSessionState> = mutableState.asStateFlow()
    private var owner: CoroutineScope?=null; private var scope: CoroutineScope?=null
    private var task: Job?=null; private var closed=false; private var stale=false; private var generation=0L
    private var prepared: PreparedSession?=null; private var admission: SessionAdmission?=null
    private var revision: Long?=null; private var lastGrant: DataGrant?=null
    private var displayRevision: Long?=null
    private val aliases=mutableMapOf<Pair<String,String>,String>()

    override fun activate(scope: CoroutineScope) = synchronized(lock) {
        check(!closed) { "SESSION_CLOSED" }
        if(owner!=null) { require(owner===scope) { "ALREADY_ACTIVE" }; return@synchronized }
        require(scope.coroutineContext[Job]?.isActive==true) { "INACTIVE_SCOPE" }
        owner=scope
        val lifetime=SupervisorJob(scope.coroutineContext[Job])
        val child=CoroutineScope(scope.coroutineContext + lifetime); this.scope=child
        lifetime.invokeOnCompletion { close() }
        child.launch(start=CoroutineStart.UNDISPATCHED) {
            guard.invalidations.collect { event -> invalidate(when(event) {
                LedgerInvalidation.BOOK_RESTORED -> SessionInvalidation.BookRestored
                LedgerInvalidation.LEDGER_CHANGED -> SessionInvalidation.LedgerChanged
                LedgerInvalidation.DATE_CHANGED -> SessionInvalidation.DateChanged
            }) }
        }
        child.launch(start=CoroutineStart.UNDISPATCHED) {
            settings.state.collect { current ->
                val changed=synchronized(lock) { (revision ?: displayRevision)?.let { current !is SettingsState.Ready || current.revision!=it } == true }
                if(changed) invalidate(SessionInvalidation.ProfileChanged)
            }
        }
    }
    override suspend fun startNewSession(grant: DataGrant): SessionCommandResult {
        val pending: Deferred<SessionCommandResult>
        synchronized(lock) {
            rejected()?.let { return it }
            if(grant.range.endInclusive.isAfter(guard.dataVersion().today)) return reject(SessionRejectCode.INVALID_GRANT)
            clearDisplayIfConfigurationChanged()
            dispose()
            if(lastGrant!=null && lastGrant!=grant) clearDisplay()
            lastGrant=grant; stale=false; revision=null; generation++
            val stamp=generation
            mutableState.value=mutableState.value.copy(status=AnalysisSessionStatus.PreparingSnapshot,sessionInfo=null,failure=null)
            pending=scope!!.async(start=CoroutineStart.LAZY) { prepare(grant,stamp) }
            register(pending)
        }
        pending.start()
        return try { pending.await() } catch(error: CancellationException) {
            pending.cancel(); withContext(NonCancellable) { pending.join() }; throw error
        }
    }
    private suspend fun prepare(grant: DataGrant, stamp: Long): SessionCommandResult {
        var created: PreparedSession?=null
        try {
            val version=guard.dataVersion()
            val selected=settings.selected() ?: return synchronized(lock) {
                clearDisplayIfConfigurationChanged()
                if(generation==stamp) mutableState.value=mutableState.value.copy(status=AnalysisSessionStatus.Idle)
                reject(SessionRejectCode.NOT_CONFIGURED)
            }
            synchronized(lock) {
                if(generation==stamp) {
                    if(displayRevision!=null && displayRevision!=selected.revision) clearDisplay()
                    revision=selected.revision
                }
            }
            created=preparer.prepare(selected,grant)
            val fence=SessionAdmission(created.token,guard,settings,selected.revision,version) { reason -> invalidate(reason,stamp) }
            fence.check()
            val resource=created
            commit(fence,stamp) {
                prepared=resource.copy(model=GuardedModelSession(resource.model,fence),tools=GuardedToolSession(resource.tools,fence))
                admission=fence
                displayRevision=selected.revision
                mutableState.value=mutableState.value.copy(status=AnalysisSessionStatus.Idle,sessionInfo=resource.displayInfo)
            }
            created=null
            return SessionCommandResult.Accepted
        } catch(error: CancellationException) {
            synchronized(lock) { if(generation==stamp && !closed) mutableState.value=mutableState.value.copy(status=AnalysisSessionStatus.Cancelled) }
            throw error
        } catch(error: Exception) {
            synchronized(lock) { if(generation==stamp && !stale && !closed) mutableState.value=mutableState.value.copy(status=AnalysisSessionStatus.Failed,
                failure=SessionFailure(if(error is AnalysisReadException) SessionFailureCode.READ_FAILED else SessionFailureCode.INTERNAL_ERROR)) }
            return reject(SessionRejectCode.PREPARATION_FAILED)
        } finally { created?.release() }
    }
    override fun send(question: String): SessionCommandResult {
        val job: Job
        synchronized(lock) {
            rejected()?.let { return it }
            if(stale) return reject(SessionRejectCode.STALE_DATA)
            if(question.isBlank() || question.codePointCount(0,question.length)>4000) return reject(SessionRejectCode.INVALID_QUESTION)
            val resource=prepared ?: return reject(SessionRejectCode.NOT_CONFIGURED)
            val fence=admission!!; val stamp=generation; val runId=UUID.randomUUID().toString()
            mutableState.value=mutableState.value.copy(status=AnalysisSessionStatus.RequestingModel,failure=null,
                messages=SessionPresentation.freeze(mutableState.value.messages+DisplayMessage(runId,DisplayRole.USER,question,emptyList())))
            job=scope!!.launch(start=CoroutineStart.LAZY) { runTurn(AgentRunRequest(runId,question),resource,fence,stamp) }
            register(job)
        }
        job.start(); return SessionCommandResult.Accepted
    }
    private suspend fun runTurn(request: AgentRunRequest, resource: PreparedSession, fence: SessionAdmission, stamp: Long) {
        var completed=false
        try {
            var answer: AgentEvent.AnswerReady?=null; var finished: AgentFinishReason?=null
            fence.check()
            runner.run(request,resource.model,resource.tools).collect { event ->
                check(finished==null)
                fence.check()
                when(event) {
                    is AgentEvent.AnswerReady -> { check(answer==null); answer=event }
                    is AgentEvent.Finished -> finished=event.reason
                    is AgentEvent.StateChanged -> commit(fence,stamp) {
                        mutableState.value=mutableState.value.copy(status=if(event.phase==AgentPhase.REQUESTING_MODEL)
                            AnalysisSessionStatus.RequestingModel else AnalysisSessionStatus.ExecutingTools)
                    }
                    is AgentEvent.EvidenceAdded -> commit(fence,stamp) {
                        require(event.evidence.snapshotId==resource.token.snapshotId)
                        val key=resource.token.snapshotId to event.evidence.id
                        check(key !in aliases)
                        val id="E${mutableState.value.evidence.size+1}"; aliases[key]=id
                        mutableState.value=mutableState.value.copy(evidence=SessionPresentation.freeze(mutableState.value.evidence+event.evidence.copy(id=id)))
                    }
                }
            }
            fence.check()
            if(finished==AgentFinishReason.COMPLETED) {
                val result=checkNotNull(answer)
                commit(fence,stamp) {
                    val mapping=result.evidenceIds.mapNotNull { id -> aliases[resource.token.snapshotId to id]?.let { id to it } }.toMap()
                    val text=Regex("\\[(E[1-9][0-9]*)]").replace(result.text) { match ->
                        mapping[match.groupValues[1]]?.let { "[$it]" } ?: "（未验证引用 ${match.groupValues[1]}）"
                    }
                    val message=DisplayMessage(UUID.randomUUID().toString(),DisplayRole.ASSISTANT,text,SessionPresentation.freeze(mapping.values.toList()))
                    mutableState.value=mutableState.value.copy(status=AnalysisSessionStatus.Completed,
                        messages=SessionPresentation.freeze(mutableState.value.messages+message),failure=null)
                }
                completed=true
            } else commit(fence,stamp) { mutableState.value=SessionPresentation.failed(mutableState.value,finished ?: AgentFinishReason.INTERNAL_ERROR) }
        } catch(error: CancellationException) {
            synchronized(lock) { if(generation==stamp && !closed) mutableState.value=mutableState.value.copy(status=AnalysisSessionStatus.Cancelled) }
            throw error
        } catch(_: Exception) {
            synchronized(lock) { if(generation==stamp && !stale && !closed) mutableState.value=SessionPresentation.failed(mutableState.value,AgentFinishReason.INTERNAL_ERROR) }
        } finally { if(!completed) synchronized(lock) { if(prepared===resource) dispose() } }
    }
    private fun commit(fence: SessionAdmission, stamp: Long, action: ()->Unit) {
        var accepted=false; var reason: SessionInvalidation?=null
        val admitted=guard.commitIfCurrent(fence.token) {
            synchronized(lock) {
                reason=fence.localReason()
                if(!closed && !stale && generation==stamp && reason==null) { action(); accepted=true }
            }
        }
        if(!admitted) fence.reject(SessionInvalidation.BookRestored)
        if(reason!=null) fence.reject(reason!!)
        if(!accepted) throw CancellationException("SESSION_REPLACED")
    }
    private fun invalidate(reason: SessionInvalidation, expected: Long?=null) = synchronized(lock) {
        if(closed || expected!=null && expected!=generation) return@synchronized
        generation++; stale=true
        if(reason in setOf(SessionInvalidation.BookRestored,SessionInvalidation.ProfileChanged,SessionInvalidation.GrantChanged)) clearDisplay()
        mutableState.value=mutableState.value.copy(status=AnalysisSessionStatus.DataChanged,failure=SessionFailure(SessionFailureCode.STALE_DATA))
        task?.cancel(); if(task==null) dispose()
    }
    override fun cancel() = synchronized(lock) {
        if(closed || task==null) return@synchronized
        generation++; mutableState.value=mutableState.value.copy(status=AnalysisSessionStatus.Cancelled)
        task?.cancel()
    }
    override fun onBackground() = cancel()
    override fun clearSession() = synchronized(lock) {
        if(closed) return@synchronized
        generation++; stale=false; revision=null; lastGrant=null
        clearDisplay()
        task?.cancel(); if(task==null) dispose()
    }
    override fun close() = synchronized(lock) {
        if(closed) return@synchronized
        closed=true; generation++; clearDisplay(); scope?.cancel(); if(task==null) dispose()
    }
    private fun register(job: Job) {
        task=job
        job.invokeOnCompletion {
            synchronized(lock) {
                if(task===job) {
                    // A cancelled dispatched coroutine may never enter its body/finally.
                    if(job.isCancelled) dispose()
                    task=null
                }
            }
        }
    }
    private fun rejected(): SessionCommandResult? = when {
        closed -> reject(SessionRejectCode.CLOSED)
        scope?.isActive!=true -> reject(SessionRejectCode.NOT_ACTIVE)
        task!=null -> reject(SessionRejectCode.BUSY)
        else -> null
    }
    private fun reject(code: SessionRejectCode) = SessionCommandResult.Rejected(code)
    private fun clearDisplayIfConfigurationChanged() {
        val config=settings.state.value as? SettingsState.Ready
        if(displayRevision!=null && (config==null || config.revision!=displayRevision || !config.settings.enabled)) clearDisplay()
    }
    private fun clearDisplay() { mutableState.value=AnalysisSessionState(); aliases.clear(); displayRevision=null }
    private fun dispose() {
        val old=prepared; prepared=null; admission=null
        try { old?.release() } catch(_: Exception) { /* All close paths attempted; never expose vendor errors. */ }
    }
}
