package com.example.monthlyexpense.analysis.engine

import com.example.monthlyexpense.analysis.domain.*
import java.time.YearMonth

internal class BudgetAnalyzer(private val snapshot: AnalysisSnapshot, private val filter: ExpenseFilter, private val check: () -> Unit) {
    fun analyze(month: YearMonth): BudgetResult {
        if (month > YearMonth.from(snapshot.today)) throw AnalysisQueryException(QueryErrorCode.OUT_OF_RANGE)
        val range = DateRange(month.atDay(1), minOf(month.atEndOfMonth(), snapshot.today))
        val rows = filter.select(AnalysisFilter(range), ExpenseScope.ALL)
        val regular = AnalysisAmounts.sum(rows.filterNot { it.isSpecial }, check) { it.amountCents }
        val special = AnalysisAmounts.sum(rows.filter { it.isSpecial }, check) { it.amountCents }
        val stored = snapshot.storedMonthlyBudgets[month]
        val inherited = snapshot.storedMonthlyBudgets.keys.filter { it < month }.maxOrNull()?.let { snapshot.storedMonthlyBudgets[it] }
        val budget = stored ?: inherited
        val origin = when { stored != null -> BudgetOrigin.STORED; inherited != null -> BudgetOrigin.INHERITED_REFERENCE; else -> BudgetOrigin.NONE }
        val daily = if (month == YearMonth.from(snapshot.today)) {
            val dayRows = filter.select(AnalysisFilter(DateRange(snapshot.today, snapshot.today)), ExpenseScope.REGULAR)
            val spent = AnalysisAmounts.sum(dayRows, check) { it.amountCents }
            CurrentDayBudget(snapshot.today, snapshot.currentDailyBudgetCents, spent, AnalysisAmounts.subtract(snapshot.currentDailyBudgetCents, spent))
        } else null
        return BudgetResult(month, range, budget, origin, regular, special, AnalysisAmounts.add(regular, special),
            budget?.let { AnalysisAmounts.subtract(it, regular) }, daily)
    }
}
