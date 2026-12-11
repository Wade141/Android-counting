package com.example.monthlyexpense.analysis.engine

import com.example.monthlyexpense.analysis.domain.*
import java.util.Locale

internal class ExpenseFilter(private val snapshot: AnalysisSnapshot, private val check: () -> Unit) {
    fun select(filter: AnalysisFilter, scope: ExpenseScope): List<AnalysisExpense> {
        check()
        AnalysisDates.requireCovered(filter.range, snapshot.grant.range)
        if (filter.keyword.codePointCount(0, filter.keyword.length) > 100 || filter.categoryKeys.size > 100 ||
            filter.minAmountCents?.let { it < 0 } == true || filter.maxAmountCents?.let { it < 0 } == true ||
            filter.minAmountCents != null && filter.maxAmountCents != null && filter.minAmountCents > filter.maxAmountCents) {
            throw AnalysisQueryException(QueryErrorCode.INVALID_QUERY)
        }
        val start = filter.range.start.atStartOfDay(snapshot.zoneId).toInstant().toEpochMilli()
        val end = filter.range.endInclusive.plusDays(1).atStartOfDay(snapshot.zoneId).toInstant().toEpochMilli()
        val keyword = filter.keyword.lowercase(Locale.ROOT)
        return snapshot.records.filter { row ->
            check()
            row.spentAt >= start && row.spentAt < end &&
                (scope == ExpenseScope.ALL || row.isSpecial == (scope == ExpenseScope.SPECIAL)) &&
                (filter.categoryKeys.isEmpty() || row.categoryKey in filter.categoryKeys) &&
                (filter.sources.isEmpty() || row.source in filter.sources) &&
                (filter.minAmountCents == null || row.amountCents >= filter.minAmountCents) &&
                (filter.maxAmountCents == null || row.amountCents <= filter.maxAmountCents) &&
                (keyword.isEmpty() || listOfNotNull(row.name, row.merchant, row.note.takeIf { snapshot.grant.allowNotes })
                    .any { it.lowercase(Locale.ROOT).contains(keyword) })
        }
    }
}
