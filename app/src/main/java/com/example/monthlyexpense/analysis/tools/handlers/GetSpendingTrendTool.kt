package com.example.monthlyexpense.analysis.tools.handlers

import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.tools.*

internal class GetSpendingTrendTool : AnalysisToolHandler {
    override val definition = ToolSchemas.definition("get_spending_trend", "Zero-filled daily or monthly totals, at most 366 points.", mapOf("bucket" to ToolSchemas.bucket()), required = listOf("bucket"))
    override fun prepare(arguments: ToolArguments, context: ToolExecutionContext): PreparedTool {
        arguments.only("filter", "scope", "bucket")
        val filter = arguments.objectValue("filter").filter(context.grant)
        val scope = arguments.enum<ExpenseScope>("scope")
        val bucket = arguments.enum<TrendBucket>("bucket")
        return PreparedTool {
            val result = context.queries.trend(filter, scope, bucket)
            EvidencePayload.Trend(context.metadata(filter.range, scope, result.count, listOf(filter)), bucket, result)
        }
    }
}
