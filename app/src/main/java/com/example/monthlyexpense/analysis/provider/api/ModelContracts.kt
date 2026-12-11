package com.example.monthlyexpense.analysis.provider.api

import com.example.monthlyexpense.analysis.tools.api.ToolCall

sealed interface ModelInput {
    data class User(val text: String) : ModelInput
    data class ToolOutput(val callId: String, val contentJson: String, val isError: Boolean = false) : ModelInput
}
data class TokenUsage(val input: Long?, val output: Long?, val total: Long?)
enum class ModelFinish { COMPLETE, TOOL_CALLS, TRUNCATED, REFUSED }
data class ModelTurn(val text: String?, val calls: List<ToolCall>, val usage: TokenUsage?, val finish: ModelFinish)
enum class ModelErrorCode { AUTHENTICATION, RATE_LIMIT, NETWORK, TIMEOUT, REQUEST_TOO_LARGE,
    RESPONSE_TOO_LARGE, CONTEXT_LIMIT, PROTOCOL, REFUSED, SESSION_CLOSED, SERVER_ERROR }
class ModelFailure(val code: ModelErrorCode, val retryAfterSeconds: Long? = null) : Exception(code.name)
