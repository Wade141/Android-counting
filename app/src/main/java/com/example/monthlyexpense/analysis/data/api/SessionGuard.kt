package com.example.monthlyexpense.analysis.data.api

import com.example.monthlyexpense.analysis.domain.SessionToken
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Process-local observation, not a durable transaction/version identifier. */
data class LedgerDataVersion(val ledger: Long, val settings: Long, val today: LocalDate, val zoneId: String)

enum class LedgerInvalidation { BOOK_RESTORED, LEDGER_CHANGED, DATE_CHANGED }

interface SessionGuard {
    /** Synchronous memory/date observation, safe inside a short commit action; no database IO. */
    fun dataVersion(): LedgerDataVersion
    suspend fun isCurrent(token: SessionToken): Boolean

    /** Restore fence only. The action must be a short, non-suspending in-memory commit. */
    fun commitIfCurrent(token: SessionToken, action: () -> Unit): Boolean

    /** Cold observation; cancellation releases subscriptions. No service or scope is started here. */
    val invalidations: Flow<LedgerInvalidation>
}
