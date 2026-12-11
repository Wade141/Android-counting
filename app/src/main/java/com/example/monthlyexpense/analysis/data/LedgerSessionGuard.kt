package com.example.monthlyexpense.analysis.data

import com.example.monthlyexpense.ExpenseDatabaseHelper
import com.example.monthlyexpense.analysis.data.api.LedgerInvalidation
import com.example.monthlyexpense.analysis.data.api.SessionGuard
import com.example.monthlyexpense.analysis.data.api.LedgerDataVersion
import com.example.monthlyexpense.analysis.domain.SessionToken
import com.example.monthlyexpense.data.CoordinatedMutation
import com.example.monthlyexpense.data.DataChangePublisher
import com.example.monthlyexpense.data.DataRevisions
import com.example.monthlyexpense.data.ForegroundPersistenceCoordinator
import com.example.monthlyexpense.data.ForegroundReadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal class LedgerSessionGuard(
    private val helper: ExpenseDatabaseHelper,
    private val coordinator: ForegroundPersistenceCoordinator,
    private val dataChanges: DataChangePublisher,
    private val ioDispatcher: CoroutineDispatcher,
    dateChanges: Flow<Unit> = emptyFlow()
) : SessionGuard {
    override fun dataVersion(): LedgerDataVersion {
        val revisions = dataChanges.revisions.value
        val zone = java.time.ZoneId.systemDefault()
        return LedgerDataVersion(revisions.ledger, revisions.settings, java.time.LocalDate.now(zone), zone.id)
    }
    override suspend fun isCurrent(token: SessionToken): Boolean = withContext(ioDispatcher) {
        if (!admitted(token)) return@withContext false
        val ticket = coordinator.readTicket() ?: return@withContext false
        try {
            when (val read = coordinator.runRead(ticket) {
                if (!admitted(token)) false else cancellableLedgerRead { signal, checkActive ->
                    checkActive()
                    helper.withAnalysisReadOnlyDatabase { AnalysisSnapshotQuery().generation(it, signal) == token.bookGeneration }
                }
            }) {
                is CoordinatedMutation.Executed -> read.value && coordinator.isReadCurrent(ticket) && admitted(token)
                CoordinatedMutation.Rejected -> false
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { coroutineContext.ensureActive(); false }
    }

    override fun commitIfCurrent(token: SessionToken, action: () -> Unit): Boolean {
        if (!admitted(token)) return false
        val ticket = coordinator.readTicket() ?: return false
        return when (val commit = coordinator.commitReadIfCurrent(ticket) {
            if (admitted(token)) { action(); true } else false
        }) {
            is CoordinatedMutation.Executed -> commit.value
            CoordinatedMutation.Rejected -> false
        }
    }

    private fun admitted(token: SessionToken): Boolean = coordinator.readState.value.let {
        !it.restoring && !it.durableRestorePending && it.epoch == token.epoch
    }

    override val invalidations: Flow<LedgerInvalidation> = merge(
        flow {
            var previous: ForegroundReadState? = null
            coordinator.readState.collect { next ->
                if (next.restoring || next.durableRestorePending || previous?.let { it.epoch != next.epoch } == true) {
                    emit(LedgerInvalidation.BOOK_RESTORED)
                }
                previous = next
            }
        },
        flow {
            var previous: DataRevisions? = null
            dataChanges.revisions.collect { next ->
                // Host SETTINGS includes categories and budgets; AI settings are observed by the session layer.
                if (previous?.let { it.ledger != next.ledger || it.settings != next.settings } == true) emit(LedgerInvalidation.LEDGER_CHANGED)
                previous = next
            }
        },
        dateChanges.map { LedgerInvalidation.DATE_CHANGED }
    )
}
