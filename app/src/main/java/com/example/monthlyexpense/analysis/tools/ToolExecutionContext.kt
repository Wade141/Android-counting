package com.example.monthlyexpense.analysis.tools

import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.engine.api.ExpenseAnalysisQueries
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal class ToolExecutionContext(val snapshotId: String, val grant: DataGrant, val today: LocalDate, val zoneId: ZoneId,
    val capturedAt: Instant, val categories: List<AnalysisCategory>, val recordCount: Int,
    val queries: ExpenseAnalysisQueries, val paging: ToolPaging) {
    fun metadata(range: DateRange, scope: ExpenseScope, count: Int, filters: List<AnalysisFilter> = listOf(AnalysisFilter(range))) =
        EvidenceMetadata(snapshotId, range, zoneId.id, scope, count, filters = filters)
}
internal data class PreparedTool(val requiresDetails: Boolean = false, val execute: () -> EvidencePayload)
internal interface AnalysisToolHandler {
    val definition: com.example.monthlyexpense.analysis.tools.api.ToolDefinition
    val requiresDetails: Boolean get() = false
    fun prepare(arguments: ToolArguments, context: ToolExecutionContext): PreparedTool
}
