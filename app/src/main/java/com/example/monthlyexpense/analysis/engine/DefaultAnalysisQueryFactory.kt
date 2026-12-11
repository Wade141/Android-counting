package com.example.monthlyexpense.analysis.engine

import com.example.monthlyexpense.analysis.domain.AnalysisSnapshot
import com.example.monthlyexpense.analysis.engine.api.*

internal class DefaultAnalysisQueryFactory : AnalysisQueryFactory {
    override fun bind(snapshot: AnalysisSnapshot, checkActive: () -> Unit): ExpenseAnalysisQueries = ExpenseAnalysisEngine(snapshot, checkActive)
}
