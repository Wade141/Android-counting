package com.example.monthlyexpense.analysis.runtime

import com.example.monthlyexpense.analysis.provider.api.TokenUsage
import com.example.monthlyexpense.analysis.runtime.api.AgentFinishReason
import com.example.monthlyexpense.analysis.tools.api.ToolResult
import java.time.Clock

internal data class RunLimits(val modelRequests: Int = 6, val toolExecutions: Int = 12,
    val corrections: Int = 2, val timeoutMillis: Long = 180000) {
    init { require(modelRequests in 1..6 && toolExecutions in 1..12 && corrections in 0..2 && timeoutMillis in 1..180000) }
}
internal class RunStopped(val reason: AgentFinishReason) : RuntimeException(reason.name)
internal class RunBudget(private val limits: RunLimits, private val clock: Clock) {
    private val start = clock.instant()
    private var models = 0; private var tools = 0; private var corrections = 0
    private var previous: String? = null; private var repeats = 0
    private val cache = mutableMapOf<String, Pair<String, ToolResult>>()
    private var input: Long? = 0; private var output: Long? = 0; private var total: Long? = 0
    private var hasUsage = false
    fun checkTime() { if (java.time.Duration.between(start,clock.instant()).toMillis() >= limits.timeoutMillis) stop() }
    fun model() { checkTime(); if (models++ >= limits.modelRequests) stop() }
    fun cached(id: String, identity: String): ToolResult? = cache[id]?.let {
        if (it.first != identity) throw RunStopped(AgentFinishReason.MODEL_FAILED)
        it.second
    }
    fun tool(identity: String) {
        checkTime()
        repeats = if (previous == identity) repeats + 1 else 1; previous = identity
        if (repeats >= 3 || tools++ >= limits.toolExecutions) stop()
    }
    fun remember(id: String, identity: String, result: ToolResult) { cache[id] = identity to result }
    fun correction() { if (corrections++ >= limits.corrections) stop() }
    fun usage(value: TokenUsage?) {
        hasUsage = hasUsage || value != null
        fun add(a: Long?, b: Long?): Long? = if (a == null || b == null) null else try { Math.addExact(a,b) } catch (_: ArithmeticException) { null }
        input=add(input,value?.input); output=add(output,value?.output); total=add(total,value?.total)
    }
    fun usage(): TokenUsage? = if(hasUsage) TokenUsage(input,output,total) else null
    private fun stop(): Nothing = throw RunStopped(AgentFinishReason.LIMIT_REACHED)
}
