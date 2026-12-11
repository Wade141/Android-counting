package com.example.monthlyexpense.analysis.runtime

import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.runtime.api.*
import com.example.monthlyexpense.analysis.tools.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.Clock
import java.util.Collections

/** Single-turn orchestration only: no ledger, profile, credentials, history or child job. */
internal class AnalysisAgentRuntime(private val limits: RunLimits, private val clock: Clock) : AgentRunner {
    override fun run(request: AgentRunRequest, model: CloudModelSession, tools: ToolSession): Flow<AgentEvent> {
        val monitor=Any(); var collected=false
        return flow {
            synchronized(monitor) { check(!collected); collected=true }
            if (request.runId.isBlank() || request.question.isBlank() || request.question.codePointCount(0,request.question.length)>4000)
                throw RunStopped(AgentFinishReason.INTERNAL_ERROR)
            val budget=RunBudget(limits,clock)
            val known=linkedSetOf<String>()
            val completed=withTimeoutOrNull(limits.timeoutMillis) {
                tools.beginTurn(request.runId)
                var inputs: List<ModelInput> = listOf(ModelInput.User(request.question))
                while(true) {
                    currentCoroutineContext().ensureActive(); budget.model()
                    emit(AgentEvent.StateChanged(AgentPhase.REQUESTING_MODEL))
                    val turn=model.generate(inputs); budget.checkTime(); budget.usage(turn.usage)
                    if(turn.finish==ModelFinish.TRUNCATED) throw RunStopped(AgentFinishReason.LIMIT_REACHED)
                    if(turn.finish==ModelFinish.REFUSED) throw RunStopped(AgentFinishReason.MODEL_FAILED)
                    if(turn.calls.isEmpty()) {
                        if(turn.finish!=ModelFinish.COMPLETE || turn.text.isNullOrBlank()) throw RunStopped(AgentFinishReason.MODEL_FAILED)
                        val references=Regex("\\[(E[1-9][0-9]*)]").findAll(turn.text).map { it.groupValues[1] }.filter { it in known }.distinct().toList()
                        emit(AgentEvent.AnswerReady(turn.text,Collections.unmodifiableList(references),budget.usage()))
                        break
                    }
                    if(turn.calls.size>12 || turn.calls.any { it.callId.isBlank() || it.callId.length>256 } || turn.calls.map { it.callId }.distinct().size!=turn.calls.size)
                        throw RunStopped(AgentFinishReason.MODEL_FAILED)
                    emit(AgentEvent.StateChanged(AgentPhase.EXECUTING_TOOLS))
                    val outputs=mutableListOf<ModelInput>()
                    for(call in turn.calls) {
                        currentCoroutineContext().ensureActive()
                        val identity=tools.callIdentity(call)
                        var result=budget.cached(call.callId,identity)
                        if(result==null) {
                            budget.tool(identity); result=tools.execute(call); budget.checkTime()
                            if(result.callId!=call.callId) throw RunStopped(AgentFinishReason.TOOL_FAILED)
                            when(result.status) {
                                ToolResultStatus.CORRECTABLE_ERROR -> Unit
                                ToolResultStatus.REJECTED, ToolResultStatus.FAILED -> throw RunStopped(AgentFinishReason.TOOL_FAILED)
                                ToolResultStatus.LIMIT_REACHED -> throw RunStopped(AgentFinishReason.LIMIT_REACHED)
                                ToolResultStatus.SUCCESS -> Unit
                            }
                            if(result.status==ToolResultStatus.SUCCESS) result.evidence?.let {
                                if(!known.add(it.id)) throw RunStopped(AgentFinishReason.TOOL_FAILED)
                                emit(AgentEvent.EvidenceAdded(it))
                            }
                            budget.remember(call.callId,identity,result)
                        }
                        // Feedback is bounded even when an invalid call reuses a cached result.
                        if(result.status==ToolResultStatus.CORRECTABLE_ERROR) budget.correction()
                        outputs+=ModelInput.ToolOutput(call.callId,result.contentJson,result.status==ToolResultStatus.CORRECTABLE_ERROR)
                    }
                    inputs=outputs
                }
                true
            }
            emit(AgentEvent.Finished(if(completed==true) AgentFinishReason.COMPLETED else AgentFinishReason.LIMIT_REACHED))
        }.catch { error ->
            if(error is CancellationException) throw error
            val reason=when(error) {
                is RunStopped -> error.reason
                is ModelFailure -> AgentFinishReason.MODEL_FAILED
                is ToolSessionException -> if(error.code==ToolSessionError.STALE_SESSION) AgentFinishReason.STALE_SESSION else AgentFinishReason.TOOL_FAILED
                else -> AgentFinishReason.INTERNAL_ERROR
            }
            emit(AgentEvent.Finished(reason))
        }
    }
}
