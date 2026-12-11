package com.example.monthlyexpense.analysis.tools

import com.example.monthlyexpense.analysis.domain.DataGrant
import com.example.monthlyexpense.analysis.tools.api.ToolDefinition
import com.example.monthlyexpense.analysis.tools.handlers.*
import java.util.Collections

internal class AnalysisToolRegistry(handlers: List<AnalysisToolHandler>) {
    private val handlers: Map<String, AnalysisToolHandler>
    init {
        require(handlers.map { it.definition.name }.distinct().size == handlers.size) { "Duplicate tool name" }
        this.handlers = Collections.unmodifiableMap(handlers.associateBy { it.definition.name })
    }
    fun find(name: String): AnalysisToolHandler? = handlers[name]
    fun definitions(grant: DataGrant): List<ToolDefinition> = Collections.unmodifiableList(
        handlers.values.filter { !it.requiresDetails || grant.allowDetails }.map { it.definition })
    companion object {
        fun standard() = AnalysisToolRegistry(listOf(GetLedgerContextTool(), SummarizeExpensesTool(), GetSpendingTrendTool(),
            ComparePeriodsTool(), GetBudgetStatusTool(), SearchExpensesTool()))
    }
}
