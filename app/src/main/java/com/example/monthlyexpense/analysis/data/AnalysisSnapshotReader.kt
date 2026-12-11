package com.example.monthlyexpense.analysis.data

import android.database.sqlite.SQLiteBlobTooBigException
import com.example.monthlyexpense.ExpenseDatabaseHelper
import com.example.monthlyexpense.analysis.data.api.*
import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.budget.BudgetSettings
import com.example.monthlyexpense.data.CoordinatedMutation
import com.example.monthlyexpense.data.ForegroundPersistenceCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.coroutines.coroutineContext

/** No business repository or write DAO; the host provides the shared coordinator explicitly. */
internal class AnalysisSnapshotReader(
    private val helper: ExpenseDatabaseHelper,
    private val coordinator: ForegroundPersistenceCoordinator,
    private val budgetSettings: BudgetSettings,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: Clock = Clock.systemUTC()
) : SnapshotReader {
    override suspend fun capture(grant: DataGrant, today: LocalDate, zoneId: ZoneId): AnalysisSnapshot = withContext(ioDispatcher) {
        try {
            val state = coordinator.readState.value
            if (state.restoring || state.durableRestorePending) restoring()
            val ticket = coordinator.readTicket() ?: restoring()
            val result = coordinator.runRead(ticket) {
                val admitted = coordinator.readState.value
                if (admitted.durableRestorePending || admitted.epoch != state.epoch) restoring()
                val rows = cancellableLedgerRead { signal, checkActive ->
                    helper.withAnalysisReadOnlyDatabase { db -> AnalysisSnapshotQuery().read(db, grant, zoneId, signal, checkActive) }
                }
                val snapshot = AnalysisSnapshot(
                    SessionToken(UUID.randomUUID().toString(), rows.generation, state.epoch),
                    clock.instant(), today, zoneId, grant, rows.records, rows.categories, rows.budgets,
                    budgetSettings.dailyBudgetCents
                )
                coroutineContext.ensureActive()
                if (!coordinator.isReadCurrent(ticket) || coordinator.readState.value.durableRestorePending) restoring()
                snapshot
            }
            when (result) {
                is CoordinatedMutation.Executed -> {
                    if (!coordinator.isReadCurrent(ticket)) restoring()
                    result.value
                }
                CoordinatedMutation.Rejected -> restoring()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: AnalysisReadException) {
            throw error
        } catch (_: SQLiteBlobTooBigException) {
            throw AnalysisReadException(AnalysisReadError.SNAPSHOT_TOO_LARGE)
        } catch (_: Exception) {
            coroutineContext.ensureActive()
            throw AnalysisReadException(AnalysisReadError.DATABASE_ERROR)
        }
    }

    private fun restoring(): Nothing = throw AnalysisReadException(AnalysisReadError.RESTORING)
}
