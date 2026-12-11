package com.example.monthlyexpense.analysis.engine.api

import com.example.monthlyexpense.analysis.domain.*
import java.time.YearMonth

interface ExpenseAnalysisQueries {
    fun summarize(filter: AnalysisFilter, scope: ExpenseScope, groupBy: GroupBy): SummaryResult
    fun trend(filter: AnalysisFilter, scope: ExpenseScope, bucket: TrendBucket): TrendResult
    fun compare(filterA: AnalysisFilter, filterB: AnalysisFilter, scope: ExpenseScope): ComparisonResult
    fun budget(month: YearMonth): BudgetResult
    fun search(filter: AnalysisFilter, scope: ExpenseScope, offset: Int, limit: Int): SearchResult
}
