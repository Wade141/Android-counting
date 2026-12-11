package com.example.monthlyexpense.analysis.tools.api

interface ToolSession {
    val definitions: List<ToolDefinition>
    /** Opaque, deterministic identity for name/arguments; never executes a query or spends quota. */
    fun callIdentity(call: ToolCall): String
    fun beginTurn(runId: String)
    suspend fun execute(call: ToolCall): ToolResult
    fun close()
}
enum class ToolSessionError { CLOSED, INVALID_TURN, STALE_SESSION }
class ToolSessionException(val code: ToolSessionError) : RuntimeException(code.name)
