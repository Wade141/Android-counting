package com.example.monthlyexpense.analysis.tools.handlers

import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.tools.*

internal class GetBudgetStatusTool : AnalysisToolHandler {
    override val definition = ToolSchemas.definition("get_budget_status", "Stored or inherited budget reference; regular expenses only consume budget.",
        mapOf("month" to ToolSchemas.month()), scoped = false, required = listOf("month"))
    override fun prepare(arguments: ToolArguments, context: ToolExecutionContext): PreparedTool {
        arguments.only("month")
        val month = arguments.month("month")
        return PreparedTool {
            try {
                val result = context.queries.budget(month)
                val count = context.queries.summarize(AnalysisFilter(result.range), ExpenseScope.REGULAR, GroupBy.NONE).count
                EvidencePayload.Budget(context.metadata(result.range, ExpenseScope.REGULAR, count), result)
            } catch (error: AnalysisQueryException) {
                if (error.code == QueryErrorCode.OUT_OF_RANGE) throw ToolFailure(ToolError.RANGE_INCOMPLETE)
                throw error
            }
        }
    }
}
