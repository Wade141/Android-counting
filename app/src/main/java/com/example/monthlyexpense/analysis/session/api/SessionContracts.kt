package com.example.monthlyexpense.analysis.session.api

import com.example.monthlyexpense.analysis.domain.AnalysisEvidence
import com.example.monthlyexpense.analysis.domain.DateRange
import java.time.Instant

enum class AnalysisSessionStatus { Idle, PreparingSnapshot, RequestingModel, ExecutingTools, Completed, Cancelled, Failed, LimitReached, DataChanged }
enum class DisplayRole { USER, ASSISTANT }
data class DisplayMessage(val id: String, val role: DisplayRole, val text: String, val evidenceIds: List<String>)
data class SessionDisplayInfo(val snapshotId: String, val capturedAt: Instant, val range: DateRange,
    val modelLabel: String, val destinationOrigin: String)
enum class SessionFailureCode { READ_FAILED, MODEL_FAILED, TOOL_FAILED, STALE_DATA, LIMIT_REACHED, INTERNAL_ERROR }
data class SessionFailure(val code: SessionFailureCode)
data class AnalysisSessionState(val status: AnalysisSessionStatus = AnalysisSessionStatus.Idle,
    val messages: List<DisplayMessage> = emptyList(), val evidence: List<AnalysisEvidence> = emptyList(),
    val sessionInfo: SessionDisplayInfo? = null, val failure: SessionFailure? = null)
enum class SessionRejectCode { NOT_ACTIVE, NOT_CONFIGURED, BUSY, INVALID_QUESTION, INVALID_GRANT, STALE_DATA, PREPARATION_FAILED, CLOSED }
sealed interface SessionCommandResult {
    data object Accepted : SessionCommandResult
    data class Rejected(val code: SessionRejectCode) : SessionCommandResult
}
