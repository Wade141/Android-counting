package com.example.monthlyexpense.analysis.engine

import com.example.monthlyexpense.analysis.domain.*

internal class ExpensePager(private val check: () -> Unit) {
    fun page(rows: List<AnalysisExpense>, offset: Int, limit: Int): SearchResult {
        if (offset < 0 || offset > rows.size || limit !in 1..50) throw AnalysisQueryException(QueryErrorCode.INVALID_QUERY)
        val sorted = rows.sortedWith { a, b -> check(); val date = b.spentAt.compareTo(a.spentAt); if (date != 0) date else b.id.compareTo(a.id) }
        val end = minOf(offset + limit, rows.size)
        return SearchResult(sorted.subList(offset, end).toList(), rows.size, AnalysisAmounts.sum(rows, check) { it.amountCents }, end.takeIf { it < rows.size })
    }
}
