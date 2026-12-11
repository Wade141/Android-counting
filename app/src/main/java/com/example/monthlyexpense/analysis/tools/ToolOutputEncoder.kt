package com.example.monthlyexpense.analysis.tools

import com.example.monthlyexpense.analysis.domain.*
import org.json.JSONArray
import org.json.JSONObject

internal class ToolOutputEncoder {
    fun encode(evidence: AnalysisEvidence): String {
        val payload = evidence.payload
        val meta = payload.metadata
        val data = when (payload) {
            is EvidencePayload.Context -> obj("capturedAt" to payload.capturedAt, "categories" to array(payload.categories) { obj("key" to it.key, "name" to it.name) },
                "sources" to JSONArray(payload.sources.map { it.name }), "allowDetails" to payload.allowDetails, "allowNotes" to payload.allowNotes)
            is EvidencePayload.Summary -> summary(payload.result).put("groupBy", payload.groupBy.name)
            is EvidencePayload.Trend -> obj("bucket" to payload.bucket.name, "count" to payload.result.count, "totalCents" to payload.result.totalCents,
                "points" to array(payload.result.points) { obj("period" to it.period, "count" to it.count, "totalCents" to it.totalCents) })
            is EvidencePayload.Comparison -> comparison(payload.result)
            is EvidencePayload.Budget -> budget(payload.result)
            is EvidencePayload.ExpensePage -> obj("count" to meta.count, "totalCents" to payload.totalCents, "nextCursor" to payload.nextCursor,
                "items" to array(payload.items) { row ->
                    obj("date" to row.date, "amountCents" to row.amountCents, "categoryName" to row.categoryName, "name" to row.name,
                        "source" to row.source.name, "merchant" to row.merchant).also { if (row.note != null) it.put("note", row.note) }
                })
        }
        val json = obj("evidenceId" to evidence.id, "toolName" to evidence.toolName, "querySummary" to evidence.querySummary,
            "metadata" to obj("snapshotId" to meta.snapshotId, "range" to range(meta.range), "timezone" to meta.zoneId,
                "scope" to meta.scope.name, "currency" to meta.currency, "count" to meta.count, "complete" to meta.complete,
                "filters" to array(meta.filters) { filter -> obj("range" to range(filter.range), "keyword" to filter.keyword,
                    "categoryKeys" to JSONArray(filter.categoryKeys.sorted()), "sources" to JSONArray(filter.sources.map { it.name }.sorted()),
                    "minAmountCents" to filter.minAmountCents, "maxAmountCents" to filter.maxAmountCents) }), "data" to data).toString()
        if (json.toByteArray(Charsets.UTF_8).size > 64 * 1024) throw ToolFailure(ToolError.LIMIT_EXCEEDED)
        return json
    }
    fun error(code: ToolError): String = obj("error" to obj("code" to code.name, "message" to when (code) {
        ToolError.INVALID_ARGUMENT -> "Invalid tool arguments."
        ToolError.PERMISSION_DENIED -> "Detail permission required."
        ToolError.OUT_OF_SCOPE -> "Query exceeds the authorized range."
        ToolError.INVALID_CURSOR -> "Cursor does not match this query and session."
        ToolError.LIMIT_EXCEEDED -> "Analysis limit exceeded; narrow the query."
        ToolError.RANGE_INCOMPLETE -> "Full month-to-date authorization required."
        ToolError.AMOUNT_OVERFLOW -> "Amount cannot be represented safely."
        ToolError.UNKNOWN_TOOL -> "Unknown analysis tool."
        ToolError.INTERNAL_ERROR -> "Analysis failed."
    })).toString()
    private fun summary(result: SummaryResult) = obj("count" to result.count, "totalCents" to result.totalCents,
        "groups" to array(result.groups) { obj("key" to it.key, "label" to it.label, "count" to it.count, "totalCents" to it.totalCents, "isOther" to it.isOther) })
    private fun comparison(result: ComparisonResult) = obj("periodA" to range(result.periodA), "periodB" to range(result.periodB),
        "daysA" to result.daysA, "daysB" to result.daysB, "summaryA" to summary(result.summaryA), "summaryB" to summary(result.summaryB),
        "deltaCents" to result.deltaCents, "deltaPercent" to result.deltaPercent,
        "categories" to array(result.categories) { obj("key" to it.key, "label" to it.label, "totalACents" to it.totalACents,
            "totalBCents" to it.totalBCents, "deltaCents" to it.deltaCents, "isOther" to it.isOther) })
    private fun budget(result: BudgetResult) = obj("month" to result.month.toString(), "budgetCents" to result.budgetCents,
        "origin" to result.origin.name, "regularTotalCents" to result.regularTotalCents, "specialTotalCents" to result.specialTotalCents,
        "allTotalCents" to result.allTotalCents, "remainingCents" to result.remainingCents, "currentDay" to result.currentDay?.let {
            obj("date" to it.date.toString(), "budgetCents" to it.budgetCents, "regularSpentCents" to it.regularSpentCents, "remainingCents" to it.remainingCents)
        })
    private fun range(range: DateRange) = obj("startDate" to range.start.toString(), "endDate" to range.endInclusive.toString())
    private fun obj(vararg pairs: Pair<String, Any?>): JSONObject = JSONObject().also { obj -> pairs.forEach { obj.put(it.first, it.second ?: JSONObject.NULL) } }
    private fun <T> array(values: List<T>, encode: (T) -> JSONObject): JSONArray = JSONArray().also { array -> values.forEach { array.put(encode(it)) } }
}
