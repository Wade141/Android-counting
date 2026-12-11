package com.example.monthlyexpense.analysis.tools.api

import com.example.monthlyexpense.analysis.domain.AnalysisEvidence

data class ToolDefinition(val name: String, val description: String, val parametersJson: String)
data class ToolCall(val callId: String, val name: String, val argumentsJson: String)
enum class ToolResultStatus { SUCCESS, CORRECTABLE_ERROR, REJECTED, LIMIT_REACHED, FAILED }
data class ToolResult(val callId: String, val contentJson: String, val evidence: AnalysisEvidence?,
    val status: ToolResultStatus = if (evidence == null) ToolResultStatus.FAILED else ToolResultStatus.SUCCESS)
