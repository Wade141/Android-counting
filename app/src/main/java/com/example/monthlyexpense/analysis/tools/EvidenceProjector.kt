package com.example.monthlyexpense.analysis.tools

import com.example.monthlyexpense.analysis.domain.*
import java.util.Collections

/** One authorized representation feeds both local cards and cloud JSON. */
internal class EvidenceProjector {
    fun project(payload: EvidencePayload, grant: DataGrant): EvidencePayload {
        val metadata = payload.metadata.copy(filters = frozen(payload.metadata.filters.map {
            it.copy(categoryKeys = Collections.unmodifiableSet(LinkedHashSet(it.categoryKeys)),
                sources = Collections.unmodifiableSet(LinkedHashSet(it.sources)))
        }))
        return when (payload) {
        is EvidencePayload.ExpensePage -> {
            if (!grant.allowDetails) throw ToolFailure(ToolError.PERMISSION_DENIED)
            payload.copy(metadata = metadata, items = frozen(payload.items.map { it.copy(note = it.note.takeIf { grant.allowNotes }) }))
        }
        is EvidencePayload.Summary -> {
            if (payload.groupBy == GroupBy.MERCHANT && !grant.allowDetails) throw ToolFailure(ToolError.PERMISSION_DENIED)
            payload.copy(metadata = metadata, result = payload.result.copy(groups = frozen(payload.result.groups)))
        }
        is EvidencePayload.Context -> payload.copy(metadata = metadata, categories = frozen(payload.categories), sources = frozen(payload.sources),
            allowDetails = grant.allowDetails, allowNotes = grant.allowNotes)
        is EvidencePayload.Trend -> payload.copy(metadata = metadata, result = payload.result.copy(points = frozen(payload.result.points)))
        is EvidencePayload.Comparison -> payload.copy(metadata = metadata, result = payload.result.copy(
            summaryA = payload.result.summaryA.copy(groups = frozen(payload.result.summaryA.groups)),
            summaryB = payload.result.summaryB.copy(groups = frozen(payload.result.summaryB.groups)),
            categories = frozen(payload.result.categories)))
        is EvidencePayload.Budget -> payload.copy(metadata = metadata)
        }
    }
    private fun <T> frozen(values: List<T>): List<T> = Collections.unmodifiableList(ArrayList(values))
}
