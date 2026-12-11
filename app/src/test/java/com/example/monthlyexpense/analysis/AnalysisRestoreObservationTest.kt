package com.example.monthlyexpense.analysis

import android.app.Application
import com.example.monthlyexpense.analysis.data.AnalysisSnapshotReader
import com.example.monthlyexpense.analysis.data.LedgerSessionGuard
import com.example.monthlyexpense.analysis.data.api.LedgerInvalidation
import com.example.monthlyexpense.analysis.domain.DataGrant
import com.example.monthlyexpense.analysis.domain.DateRange
import com.example.monthlyexpense.analysis.AnalysisTestLedger.Companion.TODAY
import com.example.monthlyexpense.analysis.AnalysisTestLedger.Companion.ZONE
import com.example.monthlyexpense.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AnalysisRestoreObservationTest {
    private lateinit var ledger: AnalysisTestLedger
    @Before fun setup() { ledger = AnalysisTestLedger() }
    @After fun cleanup() { ledger.close() }

    @Test fun readState_isImmediateAndCoversRestoreOutcomes() = runTest {
        val coordinator = ledger.coordinator
        assertEquals(ForegroundReadState(0, false, false), coordinator.readState.value)
        for (commit in listOf(RestoreCommit.NotRestored, RestoreCommit.Restored(ForegroundSettingsBaseline(true, true, true)), RestoreCommit.SettingsPending)) {
            val before = coordinator.currentEpoch
            val ticket = requireNotNull(coordinator.beginRestore())
            assertEquals(ForegroundReadState(before + 1, true, false), coordinator.readState.value)
            coordinator.runRestore(ticket, { commit }, { throw IllegalStateException("refresh failure") })
            assertFalse(coordinator.readState.value.restoring)
            assertEquals(commit == RestoreCommit.SettingsPending, coordinator.readState.value.durableRestorePending)
        }
        assertNotNull(coordinator.readTicket()) // Existing home-read contract remains unchanged.
        assertNull(coordinator.mutationTicket())
        val pendingEpoch = coordinator.currentEpoch
        coordinator.setDurableRestorePending(false)
        assertEquals(ForegroundReadState(pendingEpoch + 1, false, false), coordinator.readState.value)
        assertNotNull(coordinator.mutationTicket())
    }

    @Test fun exceptionAndCancellation_publishEndOfRestore() = runTest {
        for (failure in listOf(IllegalStateException("restore failed"), CancellationException("cancelled"))) {
            val ticket = requireNotNull(ledger.coordinator.beginRestore())
            try { ledger.coordinator.runRestore(ticket, { throw failure }, {}); fail("exception swallowed") }
            catch (caught: Exception) { assertSame(failure, caught) }
            assertFalse(ledger.coordinator.readState.value.restoring)
            assertEquals(ledger.coordinator.currentEpoch, ledger.coordinator.readState.value.epoch)
        }
    }

    @Test fun guard_rejectsOldEpochWithoutFlowCollection() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val snapshot = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, dispatcher)
            .capture(DataGrant(DateRange(TODAY.minusMonths(1), TODAY), false, false), TODAY, ZONE)
        val guard = LedgerSessionGuard(ledger.helper, ledger.coordinator, DataChangePublisher(), dispatcher)
        assertTrue(guard.isCurrent(snapshot.token))
        var shown = 0
        assertTrue(guard.commitIfCurrent(snapshot.token) { shown++ })
        val ticket = requireNotNull(ledger.coordinator.beginRestore())
        assertFalse(guard.isCurrent(snapshot.token))
        assertFalse(guard.commitIfCurrent(snapshot.token) { shown++ })
        ledger.coordinator.runRestore(ticket, { RestoreCommit.NotRestored }, {})
        assertFalse(guard.commitIfCurrent(snapshot.token) { shown++ })
        assertEquals(1, shown)
    }

    @Test fun guard_checksGenerationAndRefusesPendingRestore() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val snapshot = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, dispatcher)
            .capture(DataGrant(DateRange(TODAY, TODAY), false, false), TODAY, ZONE)
        val guard = LedgerSessionGuard(ledger.helper, ledger.coordinator, DataChangePublisher(), dispatcher)
        assertFalse(guard.isCurrent(snapshot.token.copy(bookGeneration = "different-book")))
        ledger.coordinator.setDurableRestorePending(true)
        assertFalse(guard.isCurrent(snapshot.token))
        assertFalse(guard.commitIfCurrent(snapshot.token.copy(epoch = ledger.coordinator.currentEpoch)) { fail("pending settings") })
    }

    @Test fun invalidations_coverLedgerSettingsDateAndRestoreButNotReview() = runTest {
        val publisher = DataChangePublisher()
        val dateChanges = MutableSharedFlow<Unit>()
        val guard = LedgerSessionGuard(ledger.helper, ledger.coordinator, publisher, StandardTestDispatcher(testScheduler), dateChanges)
        val events = mutableListOf<LedgerInvalidation>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { guard.invalidations.collect { events += it } }
        testScheduler.runCurrent()
        assertTrue(events.isEmpty())
        publisher.publish(setOf(DataDomain.REVIEW))
        testScheduler.runCurrent()
        assertTrue(events.isEmpty())
        publisher.publish(setOf(DataDomain.LEDGER))
        testScheduler.runCurrent()
        publisher.publish(setOf(DataDomain.SETTINGS))
        testScheduler.runCurrent()
        dateChanges.emit(Unit)
        testScheduler.runCurrent()
        ledger.coordinator.beginRestore()
        testScheduler.runCurrent()
        assertEquals(listOf(LedgerInvalidation.LEDGER_CHANGED, LedgerInvalidation.LEDGER_CHANGED,
            LedgerInvalidation.DATE_CHANGED, LedgerInvalidation.BOOK_RESTORED), events)
    }

    @Test fun synchronousDataVersionDetectsOrdinaryChangesWithoutChangingRestoreEpoch() = runTest {
        val publisher=DataChangePublisher()
        val guard=LedgerSessionGuard(ledger.helper,ledger.coordinator,publisher,StandardTestDispatcher(testScheduler))
        val before=guard.dataVersion(); val epoch=ledger.coordinator.currentEpoch
        publisher.publish(setOf(DataDomain.REVIEW))
        assertEquals(before,guard.dataVersion())
        publisher.publish(setOf(DataDomain.LEDGER))
        assertEquals(before.ledger+1,guard.dataVersion().ledger)
        publisher.publish(setOf(DataDomain.SETTINGS))
        assertEquals(before.settings+1,guard.dataVersion().settings)
        assertEquals(epoch,ledger.coordinator.currentEpoch)
    }
}
