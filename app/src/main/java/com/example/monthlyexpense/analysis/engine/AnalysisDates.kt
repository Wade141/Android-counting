package com.example.monthlyexpense.analysis.engine

import com.example.monthlyexpense.analysis.domain.*
import java.time.temporal.ChronoUnit

internal object AnalysisDates {
    fun requireCovered(range: DateRange, grant: DateRange) {
        if (range.start < grant.start || range.endInclusive > grant.endInclusive) throw AnalysisQueryException(QueryErrorCode.OUT_OF_RANGE)
    }
    fun days(range: DateRange): Long = ChronoUnit.DAYS.between(range.start, range.endInclusive) + 1
}
