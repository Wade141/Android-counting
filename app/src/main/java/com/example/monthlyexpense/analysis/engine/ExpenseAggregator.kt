package com.example.monthlyexpense.analysis.engine

import com.example.monthlyexpense.analysis.domain.*

internal class ExpenseAggregator(categories: List<AnalysisCategory>, private val check: () -> Unit) {
    private val names = categories.associate { it.key to it.name }
    fun summarize(rows: List<AnalysisExpense>, groupBy: GroupBy): SummaryResult =
        SummaryResult(rows.size, AnalysisAmounts.sum(rows, check) { it.amountCents }, compact(groups(rows, groupBy)))

    fun groups(rows: List<AnalysisExpense>, groupBy: GroupBy): List<SummaryGroup> {
        if (groupBy == GroupBy.NONE) return emptyList()
        val groups = linkedMapOf<String?, SummaryGroup>()
        rows.forEach { row ->
            check()
            val key = when (groupBy) { GroupBy.CATEGORY -> row.categoryKey; GroupBy.SOURCE -> row.source.name; else -> row.merchant }
            val label = if (groupBy == GroupBy.CATEGORY) names[key] ?: key.orEmpty() else key ?: "Unknown merchant"
            val previous = groups[key]
            groups[key] = SummaryGroup(key, label, (previous?.count ?: 0) + 1, AnalysisAmounts.add(previous?.totalCents ?: 0, row.amountCents))
        }
        return groups.values.sortedWith(compareByDescending<SummaryGroup> { it.totalCents }.thenBy { it.key })
    }
    private fun compact(groups: List<SummaryGroup>): List<SummaryGroup> {
        if (groups.size <= 100) return groups
        val tail = groups.drop(99)
        return groups.take(99) + SummaryGroup(null, "Other", tail.sumOf { it.count }, AnalysisAmounts.sum(tail, check) { it.totalCents }, true)
    }
}
