package com.example.monthlyexpense.analysis.tools.handlers

import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.tools.*

internal class GetLedgerContextTool : AnalysisToolHandler {
    override val definition = ToolSchemas.definition("get_ledger_context", "Read snapshot range, categories, sources and grants.", scoped = false)
    override fun prepare(arguments: ToolArguments, context: ToolExecutionContext): PreparedTool {
        arguments.only()
        return PreparedTool { EvidencePayload.Context(context.metadata(context.grant.range, ExpenseScope.ALL, context.recordCount),
            context.capturedAt.toString(), context.categories, AnalysisSource.entries.toList(), context.grant.allowDetails, context.grant.allowNotes) }
    }
}
