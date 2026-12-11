package com.example.monthlyexpense.analysis.engine.api

import com.example.monthlyexpense.analysis.domain.AnalysisSnapshot

interface AnalysisQueryFactory {
    /** Bind a pure cooperative check to this query execution; no dispatcher or platform token escapes. */
    fun bind(snapshot: AnalysisSnapshot, checkActive: () -> Unit = {}): ExpenseAnalysisQueries
}
