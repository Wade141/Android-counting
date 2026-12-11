package com.example.monthlyexpense.analysis.runtime.api

import com.example.monthlyexpense.analysis.provider.api.CloudModelSession
import com.example.monthlyexpense.analysis.tools.api.ToolSession
import kotlinx.coroutines.flow.Flow

interface AgentRunner {
    /** Cold, single-collection flow. Cancellation propagates; resource ownership stays with the caller. */
    fun run(request: AgentRunRequest, model: CloudModelSession, tools: ToolSession): Flow<AgentEvent>
}
