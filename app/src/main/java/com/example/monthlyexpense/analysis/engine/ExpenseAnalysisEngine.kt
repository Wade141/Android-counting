package com.example.monthlyexpense.analysis.engine

import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.engine.api.ExpenseAnalysisQueries
import java.time.YearMonth

/** Delegates only: each algorithm owns its accounting rules; no transport, JSON or host services. */
internal class ExpenseAnalysisEngine(snapshot: AnalysisSnapshot, checkActive: () -> Unit) : ExpenseAnalysisQueries {
    private val filter = ExpenseFilter(snapshot, checkActive)
    private val aggregator = ExpenseAggregator(snapshot.categories, checkActive)
    private val trends = TrendAnalyzer(snapshot.zoneId, checkActive)
    private val comparisons = PeriodComparator(aggregator, checkActive)
    private val budgets = BudgetAnalyzer(snapshot, filter, checkActive)
    private val pager = ExpensePager(checkActive)
    override fun summarize(filter: AnalysisFilter, scope: ExpenseScope, groupBy: GroupBy) = aggregator.summarize(this.filter.select(filter, scope), groupBy)
    override fun trend(filter: AnalysisFilter, scope: ExpenseScope, bucket: TrendBucket) = trends.analyze(this.filter.select(filter, scope), filter.range, bucket)
    override fun compare(filterA: AnalysisFilter, filterB: AnalysisFilter, scope: ExpenseScope) =
        comparisons.compare(filter.select(filterA, scope), filter.select(filterB, scope), filterA.range, filterB.range)
    override fun budget(month: YearMonth) = budgets.analyze(month)
    override fun search(filter: AnalysisFilter, scope: ExpenseScope, offset: Int, limit: Int) = pager.page(this.filter.select(filter, scope), offset, limit)
}
