package com.example.monthlyexpense.analysis.runtime.api

import com.example.monthlyexpense.analysis.domain.AnalysisEvidence
import com.example.monthlyexpense.analysis.provider.api.TokenUsage

data class AgentRunRequest(val runId: String, val question: String)
enum class AgentPhase { REQUESTING_MODEL, EXECUTING_TOOLS }
enum class AgentFinishReason { COMPLETED, LIMIT_REACHED, MODEL_FAILED, TOOL_FAILED, STALE_SESSION, INTERNAL_ERROR }
sealed interface AgentEvent {
    data class StateChanged(val phase: AgentPhase) : AgentEvent
    data class EvidenceAdded(val evidence: AnalysisEvidence) : AgentEvent
    data class AnswerReady(val text: String, val evidenceIds: List<String>, val usage: TokenUsage?) : AgentEvent
    data class Finished(val reason: AgentFinishReason) : AgentEvent
}
