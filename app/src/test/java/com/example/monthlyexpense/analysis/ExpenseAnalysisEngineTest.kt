package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.engine.DefaultAnalysisQueryFactory
import com.example.monthlyexpense.analysis.QueryFixtures.snapshot
import com.example.monthlyexpense.analysis.QueryFixtures.expense
import com.example.monthlyexpense.analysis.QueryFixtures.filter
import com.example.monthlyexpense.analysis.QueryFixtures.range
import com.example.monthlyexpense.analysis.QueryFixtures.today
import org.junit.Assert.*
import org.junit.Test
import java.time.*
import java.util.concurrent.CancellationException

class ExpenseAnalysisEngineTest {
    private val factory = DefaultAnalysisQueryFactory()
    @Test fun scopesBudgetAndSearch_useDifferentExplicitAccounting() {
        val queries = factory.bind(snapshot())
        assertEquals(30000L, queries.summarize(filter(), ExpenseScope.ALL, GroupBy.NONE).totalCents)
        assertEquals(10000L, queries.summarize(filter(), ExpenseScope.REGULAR, GroupBy.NONE).totalCents)
        assertEquals(20000L, queries.summarize(filter(), ExpenseScope.SPECIAL, GroupBy.NONE).totalCents)
        assertEquals(5000L, queries.budget(YearMonth.of(2026, 10)).remainingCents)
        assertEquals(30000L, queries.search(filter(), ExpenseScope.ALL, 0, 50).totalCents)
    }
    @Test fun paging_reportsFullSummaryAndStableDescendingOrder() {
        val queries = factory.bind(snapshot((1L..51L).map { expense(it, 100) }))
        val first = queries.search(filter(), ExpenseScope.ALL, 0, 50)
        assertEquals(51, first.count); assertEquals(5100L, first.totalCents)
        assertEquals(50, first.items.size); assertEquals(51L, first.items.first().id); assertEquals(50, first.nextOffset)
        val last = queries.search(filter(), ExpenseScope.ALL, 50, 50)
        assertEquals(1L, last.items.single().id); assertNull(last.nextOffset)
    }
    @Test fun emptyLedgerAndZeroBase_areValidResults() {
        val queries = factory.bind(snapshot(emptyList()))
        assertEquals(0L, queries.summarize(filter(), ExpenseScope.ALL, GroupBy.NONE).totalCents)
        val comparison = queries.compare(filter(), filter(), ExpenseScope.ALL)
        assertNull(comparison.deltaPercent); assertEquals(0L, comparison.deltaCents)
        assertEquals(52, queries.trend(filter(), ExpenseScope.ALL, TrendBucket.DAY).points.size)
    }
    @Test fun comparison_usesActualRangesAndExactPercentAndCategoryKeys() {
        val queries = factory.bind(snapshot(listOf(expense(1, 15000), expense(2, 10000, at = "2026-09-10T12:00:00Z"))))
        val a = filter(DateRange(LocalDate.of(2026, 10, 1), today))
        val b = filter(DateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 22)))
        val result = queries.compare(a, b, ExpenseScope.ALL)
        assertEquals(5000L, result.deltaCents); assertEquals(0, result.deltaPercent!!.compareTo(java.math.BigDecimal("50")))
        assertEquals(22L, result.daysA); assertEquals(22L, result.daysB)
        assertEquals(5000L, result.categories.single().deltaCents)
    }
    @Test fun grouping_keepsDuplicateNamesSeparateAndMergesTailExactly() {
        val cats = (1..101).map { AnalysisCategory("c$it", "Same") }
        val queries = factory.bind(snapshot((1L..101L).map { expense(it, it, category = "c$it") }, categories = cats))
        val result = queries.summarize(filter(), ExpenseScope.ALL, GroupBy.CATEGORY)
        assertEquals(100, result.groups.size); assertEquals(5151L, result.totalCents)
        assertEquals(99, result.groups.filterNot { it.isOther }.map { it.key }.distinct().size)
        assertEquals(3L, result.groups.single { it.isOther }.totalCents)
        assertEquals(5151L, result.groups.sumOf { it.totalCents })
        val comparison = queries.compare(filter(), filter(), ExpenseScope.ALL)
        assertEquals(100, comparison.categories.size)
    }
    @Test fun trend_usesLocalDatesAndRejectsExcessPointsInsteadOfTruncation() {
        val day = LocalDate.of(2026, 3, 8)
        val grant = DataGrant(DateRange(day, day), true, false)
        val records = listOf(expense(at = "2026-03-08T04:59:59Z"), expense(2, at = "2026-03-08T05:00:00Z"),
            expense(3, at = "2026-03-09T03:59:59Z"), expense(4, at = "2026-03-09T04:00:00Z"))
        val queries = factory.bind(snapshot(records, grant, day, ZoneId.of("America/New_York")))
        assertEquals(2, queries.trend(filter(grant.range), ExpenseScope.ALL, TrendBucket.DAY).count)
        val longRange = DateRange(day.minusDays(366), day)
        val longQueries = factory.bind(snapshot(emptyList(), grant.copy(range = longRange)))
        expect(QueryErrorCode.LIMIT_EXCEEDED) { longQueries.trend(filter(longRange), ExpenseScope.ALL, TrendBucket.DAY) }
        assertEquals(13, longQueries.trend(filter(longRange), ExpenseScope.ALL, TrendBucket.MONTH).points.size)
    }
    @Test fun budget_distinguishesInheritanceAndRequiresFullCoverage() {
        val snap = snapshot(budgets = mapOf(YearMonth.of(2026, 8) to 17000L))
        val result = factory.bind(snap).budget(YearMonth.of(2026, 10))
        assertEquals(BudgetOrigin.INHERITED_REFERENCE, result.origin); assertEquals(7000L, result.remainingCents)
        assertEquals(1000L, result.currentDay!!.budgetCents); assertEquals(0L, result.currentDay.regularSpentCents)
        assertFalse(snap.storedMonthlyBudgets.containsKey(YearMonth.of(2026, 10)))
        assertNull(factory.bind(snap).budget(YearMonth.of(2026, 9)).currentDay)
        assertEquals(BudgetOrigin.NONE, factory.bind(snapshot(budgets = emptyMap())).budget(YearMonth.of(2026, 10)).origin)
        val partial = snapshot(grant = DataGrant(DateRange(LocalDate.of(2026, 10, 2), today), false, false))
        expect(QueryErrorCode.OUT_OF_RANGE) { factory.bind(partial).budget(YearMonth.of(2026, 10)) }
    }
    @Test fun filters_areLiteralAndNeverSearchUnapprovedNotes() {
        val queries = factory.bind(snapshot(listOf(expense(name = "100%_SALE"), expense(2, name = "100xyzsale"))))
        assertEquals(1, queries.summarize(filter(keyword = "%_sale"), ExpenseScope.ALL, GroupBy.NONE).count)
        assertEquals(0, queries.summarize(filter(keyword = "private"), ExpenseScope.ALL, GroupBy.NONE).count)
        val notes = factory.bind(snapshot(grant = DataGrant(range, true, true)))
        assertEquals(2, notes.summarize(filter(keyword = "PRIVATE"), ExpenseScope.ALL, GroupBy.NONE).count)
    }
    @Test fun validationAndOverflow_failClosed() {
        val queries = factory.bind(snapshot(listOf(expense(amount = Long.MAX_VALUE), expense(2, 1))))
        expect(QueryErrorCode.AMOUNT_OVERFLOW) { queries.summarize(filter(), ExpenseScope.ALL, GroupBy.NONE) }
        expect(QueryErrorCode.OUT_OF_RANGE) { queries.summarize(filter(DateRange(range.start.minusDays(1), today)), ExpenseScope.ALL, GroupBy.NONE) }
        expect(QueryErrorCode.INVALID_QUERY) { queries.search(filter(), ExpenseScope.ALL, -1, 50) }
        expect(QueryErrorCode.INVALID_QUERY) { queries.search(filter(), ExpenseScope.ALL, 0, 51) }
        expect(QueryErrorCode.INVALID_QUERY) { queries.summarize(filter(keyword = "😀".repeat(101)), ExpenseScope.ALL, GroupBy.NONE) }
        expect(QueryErrorCode.INVALID_QUERY) { queries.summarize(filter().copy(minAmountCents = 10, maxAmountCents = 1), ExpenseScope.ALL, GroupBy.NONE) }
    }
    @Test fun cooperativeCancellation_isPropagatedFromLongAlgorithms() {
        var checks = 0
        val queries = factory.bind(snapshot((1L..2000L).map { expense(it) })) {
            if (++checks == 10) throw CancellationException("cancel")
        }
        assertThrows(CancellationException::class.java) { queries.summarize(filter(), ExpenseScope.ALL, GroupBy.CATEGORY) }
    }
    @Test fun categorySourceAndAmountFilters_intersectWithoutMatchingDisplayNames() {
        val records = listOf(expense(1, 1200), expense(2, 2200), expense(3, 1500, category = "other"),
            expense(4, 1600).copy(source = AnalysisSource.ALIPAY_AUTO))
        val queries = factory.bind(snapshot(records))
        val selected = filter().copy(categoryKeys = setOf("food"), sources = setOf(AnalysisSource.MANUAL), minAmountCents = 1000, maxAmountCents = 2000)
        assertEquals(1200L, queries.summarize(selected, ExpenseScope.ALL, GroupBy.NONE).totalCents)
        assertEquals(0, queries.summarize(selected.copy(categoryKeys = setOf("Food")), ExpenseScope.ALL, GroupBy.NONE).count)
    }
    @Test fun currentDayBudget_usesOnlyCurrentDayRegularExpenses() {
        val records = listOf(expense(), expense(2, 2000, at = "2026-10-22T01:00:00Z"), expense(3, 3000, true, at = "2026-10-22T02:00:00Z"))
        val budget = factory.bind(snapshot(records)).budget(YearMonth.of(2026, 10))
        assertEquals(12000L, budget.regularTotalCents); assertEquals(15000L, budget.allTotalCents)
        assertEquals(3000L, budget.remainingCents); assertEquals(2000L, budget.currentDay!!.regularSpentCents)
        assertEquals(-1000L, budget.currentDay.remainingCents)
    }
    private fun expect(code: QueryErrorCode, block: () -> Unit) {
        val error = assertThrows(AnalysisQueryException::class.java, block)
        assertEquals(code, error.code)
    }
}
