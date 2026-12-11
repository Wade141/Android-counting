package com.example.monthlyexpense.analysis.tools.handlers

import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.tools.*

internal class SummarizeExpensesTool : AnalysisToolHandler {
    override val definition = ToolSchemas.definition("summarize_expenses", "Summarize all matching expenses; merchant groups require details.", mapOf("groupBy" to ToolSchemas.groupBy()))
    override fun prepare(arguments: ToolArguments, context: ToolExecutionContext): PreparedTool {
        arguments.only("filter", "scope", "groupBy")
        val filter = arguments.objectValue("filter").filter(context.grant)
        val scope = arguments.enum<ExpenseScope>("scope")
        val groupBy = arguments.enum("groupBy", GroupBy.NONE)
        return PreparedTool(groupBy == GroupBy.MERCHANT) {
            val result = context.queries.summarize(filter, scope, groupBy)
            EvidencePayload.Summary(context.metadata(filter.range, scope, result.count, listOf(filter)), groupBy, result)
        }
    }
}
