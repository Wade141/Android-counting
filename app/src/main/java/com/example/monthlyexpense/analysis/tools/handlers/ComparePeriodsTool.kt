package com.example.monthlyexpense.analysis.tools.handlers

import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.tools.*
import java.time.YearMonth

internal class ComparePeriodsTool : AnalysisToolHandler {
    override val definition = ToolSchemas.definition("compare_periods", "Compare A minus B; defaults to this month to date versus previous month to the same day (clamped).",
        mapOf("periodA" to ToolSchemas.period(), "periodB" to ToolSchemas.period()), filterDates = false)
    override fun prepare(arguments: ToolArguments, context: ToolExecutionContext): PreparedTool {
        arguments.only("filter", "scope", "periodA", "periodB")
        val current = YearMonth.from(context.today)
        val previous = current.minusMonths(1)
        val a = arguments.objectValue("periodA").period(DateRange(current.atDay(1), context.today))
        val b = arguments.objectValue("periodB").period(DateRange(previous.atDay(1), previous.atDay(minOf(context.today.dayOfMonth, previous.lengthOfMonth()))))
        val filter = arguments.objectValue("filter")
        val fa = filter.filter(context.grant, a); val fb = filter.filter(context.grant, b)
        val scope = arguments.enum<ExpenseScope>("scope")
        return PreparedTool {
            val result = context.queries.compare(fa, fb, scope)
            EvidencePayload.Comparison(context.metadata(a, scope, result.summaryA.count, listOf(fa, fb)), result)
        }
    }
}
