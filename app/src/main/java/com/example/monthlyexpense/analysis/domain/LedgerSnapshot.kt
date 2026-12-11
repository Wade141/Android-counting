package com.example.monthlyexpense.analysis.domain

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Collections

enum class AnalysisSource { MANUAL, WECHAT_AUTO, ALIPAY_AUTO, SCREENSHOT_OCR }
data class AnalysisCategory(val key: String, val name: String)
data class AnalysisExpense(
    val id: Long,
    val amountCents: Long,
    val categoryKey: String,
    val name: String,
    val merchant: String?,
    val note: String?,
    val spentAt: Long,
    val source: AnalysisSource,
    val isSpecial: Boolean
)

/** Owns defensive, unmodifiable copies; consumers cannot mutate captured data through casts. */
class AnalysisSnapshot(
    val token: SessionToken,
    val createdAt: Instant,
    val today: LocalDate,
    val zoneId: ZoneId,
    val grant: DataGrant,
    records: List<AnalysisExpense>,
    categories: List<AnalysisCategory>,
    storedMonthlyBudgets: Map<YearMonth, Long>,
    val currentDailyBudgetCents: Long
) {
    val records: List<AnalysisExpense> = Collections.unmodifiableList(ArrayList(records))
    val categories: List<AnalysisCategory> = Collections.unmodifiableList(ArrayList(categories))
    val storedMonthlyBudgets: Map<YearMonth, Long> = Collections.unmodifiableMap(LinkedHashMap(storedMonthlyBudgets))
}
