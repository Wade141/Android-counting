package com.example.monthlyexpense.analysis.domain

enum class ExpenseScope { ALL, REGULAR, SPECIAL }
enum class GroupBy { NONE, CATEGORY, SOURCE, MERCHANT }
enum class TrendBucket { DAY, MONTH }
data class AnalysisFilter(val range: DateRange, val keyword: String = "", val categoryKeys: Set<String> = emptySet(),
    val sources: Set<AnalysisSource> = emptySet(), val minAmountCents: Long? = null, val maxAmountCents: Long? = null)
enum class QueryErrorCode { INVALID_QUERY, OUT_OF_RANGE, AMOUNT_OVERFLOW, LIMIT_EXCEEDED }
class AnalysisQueryException(val code: QueryErrorCode) : RuntimeException(code.name)
