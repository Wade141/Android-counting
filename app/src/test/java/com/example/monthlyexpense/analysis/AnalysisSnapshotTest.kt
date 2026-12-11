package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.domain.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class AnalysisSnapshotTest {
    @Test fun constructor_detachesAllCallerOwnedCollections() {
        val today = LocalDate.of(2026, 10, 22)
        val record = AnalysisExpense(1, 123, "FOOD", "Lunch", null, null, 0, AnalysisSource.MANUAL, false)
        val category = AnalysisCategory("FOOD", "Food")
        val records = mutableListOf(record)
        val categories = mutableListOf(category)
        val month = YearMonth.from(today)
        val budgets = mutableMapOf(month to 1234L)
        val snapshot = AnalysisSnapshot(SessionToken("snapshot", "book", 0), Instant.EPOCH, today,
            ZoneId.of("UTC"), DataGrant(DateRange(today, today), false, false), records, categories, budgets, 100)

        records.clear()
        categories[0] = AnalysisCategory("OTHER", "Other")
        budgets[month] = 0

        assertEquals(listOf(record), snapshot.records)
        assertEquals(listOf(category), snapshot.categories)
        assertEquals(mapOf(month to 1234L), snapshot.storedMonthlyBudgets)
    }
}
