package com.example.monthlyexpense.analysis.session

import com.example.monthlyexpense.analysis.runtime.api.*
import com.example.monthlyexpense.analysis.session.api.*
import java.util.Collections

/** Pure display reducer; the controller alone owns state and cross-session evidence aliases. */
internal object SessionPresentation {
    fun <T> freeze(items: List<T>): List<T> = Collections.unmodifiableList(ArrayList(items))
    fun failed(state: AnalysisSessionState, reason: AgentFinishReason): AnalysisSessionState {
        val code=when(reason) {
            AgentFinishReason.MODEL_FAILED -> SessionFailureCode.MODEL_FAILED
            AgentFinishReason.TOOL_FAILED -> SessionFailureCode.TOOL_FAILED
            AgentFinishReason.LIMIT_REACHED -> SessionFailureCode.LIMIT_REACHED
            AgentFinishReason.STALE_SESSION -> SessionFailureCode.STALE_DATA
            else -> SessionFailureCode.INTERNAL_ERROR
        }
        val status=when(reason) {
            AgentFinishReason.LIMIT_REACHED -> AnalysisSessionStatus.LimitReached
            AgentFinishReason.STALE_SESSION -> AnalysisSessionStatus.DataChanged
            else -> AnalysisSessionStatus.Failed
        }
        return state.copy(status=status,failure=SessionFailure(code))
    }
}
