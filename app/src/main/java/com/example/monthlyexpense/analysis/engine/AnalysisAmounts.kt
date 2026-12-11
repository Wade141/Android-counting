package com.example.monthlyexpense.analysis.engine

import com.example.monthlyexpense.analysis.domain.*

internal object AnalysisAmounts {
    fun add(a: Long, b: Long): Long = checked { Math.addExact(a, b) }
    fun subtract(a: Long, b: Long): Long = checked { Math.subtractExact(a, b) }
    fun <T> sum(values: Iterable<T>, check: () -> Unit, amount: (T) -> Long): Long =
        values.fold(0L) { total, value -> check(); add(total, amount(value)) }
    private fun checked(action: () -> Long): Long = try { action() } catch (_: ArithmeticException) {
        throw AnalysisQueryException(QueryErrorCode.AMOUNT_OVERFLOW)
    }
}
