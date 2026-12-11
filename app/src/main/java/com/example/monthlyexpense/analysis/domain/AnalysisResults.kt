package com.example.monthlyexpense.analysis.domain

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

data class SummaryGroup(val key: String?, val label: String, val count: Int, val totalCents: Long, val isOther: Boolean = false)
data class SummaryResult(val count: Int, val totalCents: Long, val groups: List<SummaryGroup>)
data class TrendPoint(val period: String, val count: Int, val totalCents: Long)
data class TrendResult(val count: Int, val totalCents: Long, val points: List<TrendPoint>)
data class CategoryDifference(val key: String?, val label: String, val totalACents: Long, val totalBCents: Long,
    val deltaCents: Long, val isOther: Boolean = false)
data class ComparisonResult(val periodA: DateRange, val periodB: DateRange, val daysA: Long, val daysB: Long,
    val summaryA: SummaryResult, val summaryB: SummaryResult, val deltaCents: Long, val deltaPercent: BigDecimal?,
    val categories: List<CategoryDifference>)
enum class BudgetOrigin { STORED, INHERITED_REFERENCE, NONE }
data class CurrentDayBudget(val date: LocalDate, val budgetCents: Long, val regularSpentCents: Long, val remainingCents: Long)
data class BudgetResult(val month: YearMonth, val range: DateRange, val budgetCents: Long?, val origin: BudgetOrigin,
    val regularTotalCents: Long, val specialTotalCents: Long, val allTotalCents: Long, val remainingCents: Long?,
    val currentDay: CurrentDayBudget?)
data class SearchResult(val items: List<AnalysisExpense>, val count: Int, val totalCents: Long, val nextOffset: Int?)
