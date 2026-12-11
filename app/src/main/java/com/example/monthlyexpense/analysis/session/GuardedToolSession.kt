package com.example.monthlyexpense.analysis.session
import com.example.monthlyexpense.analysis.tools.api.*
internal class GuardedToolSession(private val delegate: ToolSession, private val admission: SessionAdmission) : ToolSession {
    override val definitions get() = delegate.definitions
    override fun callIdentity(call: ToolCall) = delegate.callIdentity(call)
    override fun beginTurn(runId: String) = delegate.beginTurn(runId)
    override suspend fun execute(call: ToolCall): ToolResult {
        admission.check(); val result=delegate.execute(call); admission.check(); return result
    }
    override fun close() = delegate.close()
}
