package com.example.monthlyexpense.analysis.tools.handlers

import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.tools.*
import java.time.Instant

internal class SearchExpensesTool : AnalysisToolHandler {
    override val definition = ToolSchemas.definition("search_expenses", "Read up to 50 details per page and 200 per turn, ordered by spentAt DESC then id DESC.",
        mapOf("cursor" to ToolSchemas.cursor(), "limit" to ToolSchemas.limit()))
    override val requiresDetails = true
    override fun prepare(arguments: ToolArguments, context: ToolExecutionContext): PreparedTool {
        arguments.only("filter", "scope", "cursor", "limit")
        val filter = arguments.objectValue("filter").filter(context.grant)
        val scope = arguments.enum<ExpenseScope>("scope")
        val cursor = if (arguments.has("cursor")) arguments.string("cursor") else null
        val limit = arguments.limit()
        return PreparedTool(true) {
            val offset = context.paging.offset(cursor, filter, scope)
            val result = context.queries.search(filter, scope, offset, limit)
            val next = context.paging.page(filter, scope, result)
            val categories = context.categories.associate { it.key to it.name }
            val rows = result.items.map { ExpenseEvidenceRow(Instant.ofEpochMilli(it.spentAt).atZone(context.zoneId).toLocalDate().toString(),
                it.amountCents, categories[it.categoryKey] ?: it.categoryKey, it.name, it.source, it.merchant,
                it.note.takeIf { context.grant.allowNotes }) }
            EvidencePayload.ExpensePage(context.metadata(filter.range, scope, result.count, listOf(filter)), rows, result.totalCents, next)
        }
    }
}
