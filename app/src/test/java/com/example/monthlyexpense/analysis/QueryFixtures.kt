package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.domain.*
import java.time.*

internal object QueryFixtures {
    val today: LocalDate = LocalDate.of(2026, 10, 22)
    val range = DateRange(LocalDate.of(2026, 9, 1), today)
    fun expense(id: Long = 1, amount: Long = 10000, special: Boolean = false, category: String = "food",
        name: String = "Lunch", merchant: String? = "shop", note: String? = "private", at: String = "2026-10-10T12:00:00Z") =
        AnalysisExpense(id, amount, category, name, merchant, note, Instant.parse(at).toEpochMilli(), AnalysisSource.MANUAL, special)
    fun snapshot(records: List<AnalysisExpense> = listOf(expense(), expense(2, 20000, true)),
        grant: DataGrant = DataGrant(range, true, false), today: LocalDate = this.today,
        zone: ZoneId = ZoneId.of("UTC"), budgets: Map<YearMonth, Long> = mapOf(YearMonth.of(2026, 10) to 15000L),
        categories: List<AnalysisCategory> = listOf(AnalysisCategory("food", "Food")), id: String = "snapshot") =
        AnalysisSnapshot(SessionToken(id, "book", 0), Instant.EPOCH, today, zone, grant, records, categories, budgets, 1000)
    fun filter(range: DateRange = this.range, keyword: String = "") = AnalysisFilter(range, keyword, emptySet(), emptySet(), null, null)
}
