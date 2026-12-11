package com.example.monthlyexpense.analysis.engine

import com.example.monthlyexpense.analysis.domain.*
import java.math.BigDecimal
import java.math.RoundingMode

internal class PeriodComparator(private val aggregator: ExpenseAggregator, private val check: () -> Unit) {
    fun compare(a: List<AnalysisExpense>, b: List<AnalysisExpense>, rangeA: DateRange, rangeB: DateRange): ComparisonResult {
        val sa = aggregator.summarize(a, GroupBy.NONE)
        val sb = aggregator.summarize(b, GroupBy.NONE)
        val ga = aggregator.groups(a, GroupBy.CATEGORY).associateBy { it.key }
        val gb = aggregator.groups(b, GroupBy.CATEGORY).associateBy { it.key }
        val all = (ga.keys + gb.keys).map { key ->
            check()
            val av = ga[key]?.totalCents ?: 0; val bv = gb[key]?.totalCents ?: 0
            CategoryDifference(key, (ga[key] ?: gb.getValue(key)).label, av, bv, AnalysisAmounts.subtract(av, bv))
        }.sortedWith(compareByDescending<CategoryDifference> { BigDecimal.valueOf(it.deltaCents).abs() }.thenBy { it.key })
        val groups = if (all.size <= 100) all else {
            val tail = all.drop(99)
            val av = AnalysisAmounts.sum(tail, check) { it.totalACents }; val bv = AnalysisAmounts.sum(tail, check) { it.totalBCents }
            all.take(99) + CategoryDifference(null, "Other", av, bv, AnalysisAmounts.subtract(av, bv), true)
        }
        val delta = AnalysisAmounts.subtract(sa.totalCents, sb.totalCents)
        val percent = if (sb.totalCents == 0L) null else BigDecimal.valueOf(delta).multiply(BigDecimal.valueOf(100))
            .divide(BigDecimal.valueOf(sb.totalCents), 6, RoundingMode.HALF_UP)
        return ComparisonResult(rangeA, rangeB, AnalysisDates.days(rangeA), AnalysisDates.days(rangeB), sa, sb, delta, percent, groups)
    }
}
