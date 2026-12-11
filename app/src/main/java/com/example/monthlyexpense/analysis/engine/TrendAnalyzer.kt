package com.example.monthlyexpense.analysis.engine

import com.example.monthlyexpense.analysis.domain.*
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal class TrendAnalyzer(private val zone: ZoneId, private val check: () -> Unit) {
    fun analyze(rows: List<AnalysisExpense>, range: DateRange, bucket: TrendBucket): TrendResult {
        val size = if (bucket == TrendBucket.DAY) AnalysisDates.days(range)
            else ChronoUnit.MONTHS.between(YearMonth.from(range.start), YearMonth.from(range.endInclusive)) + 1
        if (size > 366) throw AnalysisQueryException(QueryErrorCode.LIMIT_EXCEEDED)
        val points = linkedMapOf<String, TrendPoint>()
        repeat(size.toInt()) { offset ->
            check()
            val key = if (bucket == TrendBucket.DAY) range.start.plusDays(offset.toLong()).toString()
                else YearMonth.from(range.start).plusMonths(offset.toLong()).toString()
            points[key] = TrendPoint(key, 0, 0)
        }
        rows.forEach {
            check()
            val date = Instant.ofEpochMilli(it.spentAt).atZone(zone).toLocalDate()
            val key = if (bucket == TrendBucket.DAY) date.toString() else YearMonth.from(date).toString()
            val previous = points.getValue(key)
            points[key] = previous.copy(count = previous.count + 1, totalCents = AnalysisAmounts.add(previous.totalCents, it.amountCents))
        }
        return TrendResult(rows.size, AnalysisAmounts.sum(rows, check) { it.amountCents }, points.values.toList())
    }
}
