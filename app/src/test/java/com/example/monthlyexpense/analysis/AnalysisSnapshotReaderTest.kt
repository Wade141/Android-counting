package com.example.monthlyexpense.analysis

import android.app.Application
import android.database.sqlite.SQLiteException
import com.example.monthlyexpense.analysis.data.AnalysisSnapshotReader
import com.example.monthlyexpense.analysis.data.api.AnalysisReadException
import com.example.monthlyexpense.analysis.data.api.AnalysisReadError
import com.example.monthlyexpense.analysis.data.api.SnapshotReader
import com.example.monthlyexpense.analysis.domain.AnalysisSource
import com.example.monthlyexpense.analysis.domain.DataGrant
import com.example.monthlyexpense.analysis.domain.DateRange
import com.example.monthlyexpense.analysis.AnalysisTestLedger.Companion.TODAY
import com.example.monthlyexpense.analysis.AnalysisTestLedger.Companion.ZONE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AnalysisSnapshotReaderTest {
    private lateinit var ledger: AnalysisTestLedger
    private val grant = DataGrant(DateRange(LocalDate.of(2026, 9, 1), TODAY), false, false)

    @Before fun setup() { ledger = AnalysisTestLedger() }
    @After fun cleanup() { ledger.close() }

    @Test fun capture_doesNotMutateBusinessTables() = runTest {
        ledger.add(at = "2026-09-10T12:00:00Z")
        ledger.budget.dailyBudgetCents = 4321
        ledger.helper.writableDatabase.execSQL("INSERT INTO monthly_budgets VALUES('2026-08', 100000)")
        val before = ledger.businessRows()
        val reader: SnapshotReader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler))
        val snapshot = reader.capture(grant, TODAY, ZONE)
        assertEquals(before, ledger.businessRows())
        assertEquals(9, ledger.helper.readableDatabase.version)
        assertEquals(4321L, snapshot.currentDailyBudgetCents)
        assertEquals(mapOf(YearMonth.of(2026, 8) to 100000L), snapshot.storedMonthlyBudgets)
        assertFalse(snapshot.storedMonthlyBudgets.containsKey(YearMonth.of(2026, 10)))
        assertEquals(4321L, ledger.budget.dailyBudgetCents)
    }

    @Test fun capture_includesArchivedAndUnarchived() = runTest {
        ledger.add(at = "2026-09-10T12:00:00Z", archived = true)
        ledger.add(special = true, source = "SCREENSHOT_OCR")
        ledger.add(at = "2026-08-31T23:59:59Z")
        ledger.add(at = "2026-10-23T00:00:00Z")
        val reader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler))
        val snapshot = reader.capture(grant, TODAY, ZONE)
        assertEquals(2, snapshot.records.size)
        assertEquals(2468L, snapshot.records.sumOf { it.amountCents })
        assertEquals(AnalysisSource.SCREENSHOT_OCR, snapshot.records.first().source)
        assertTrue(snapshot.records.first().isSpecial)
        assertNotEquals(snapshot.token.snapshotId, reader.capture(grant, TODAY, ZONE).token.snapshotId)
    }

    @Test fun capture_doesNotReadUnapprovedNotes() = runTest {
        // A disallowed note larger than the entire quota must not be selected or counted.
        ledger.add(note = "密".repeat(3_000_000))
        val reader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler))
        assertNull(reader.capture(grant, TODAY, ZONE).records.single().note)
        assertNull(reader.capture(grant.copy(allowDetails = true), TODAY, ZONE).records.single().note)
        expectReadError(AnalysisReadError.SNAPSHOT_TOO_LARGE) {
            reader.capture(grant.copy(allowDetails = true, allowNotes = true), TODAY, ZONE)
        }
    }

    @Test fun capture_readsNotesOnlyWithBothGrants() = runTest {
        ledger.add()
        val reader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler))
        assertEquals("private note", reader.capture(grant.copy(allowDetails = true, allowNotes = true), TODAY, ZONE).records.single().note)
        assertThrows(IllegalArgumentException::class.java) { grant.copy(allowNotes = true) }
        assertThrows(IllegalArgumentException::class.java) { DateRange(TODAY, TODAY.minusDays(1)) }
    }

    @Test fun capture_rejects20001Rows() = runTest {
        ledger.addMany(20_000)
        val reader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler))
        val start = System.nanoTime()
        val usedBefore = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()
        assertEquals(20_000, reader.capture(grant, TODAY, ZONE).records.size)
        println("T1 20000-row JVM sample: elapsedMs=${(System.nanoTime() - start) / 1_000_000}, heapDeltaBytes=${Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory() - usedBefore}; not device peak memory")
        ledger.add()
        expectReadError(AnalysisReadError.SNAPSHOT_TOO_LARGE) { reader.capture(grant, TODAY, ZONE) }
        assertFalse(ledger.helper.readableDatabase.inTransaction())
    }

    @Test fun capture_rejectsStringBudgetOver8MiB() = runTest {
        ledger.addMany(3_000, name = "费".repeat(1000))
        val reader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler))
        expectReadError(AnalysisReadError.SNAPSHOT_TOO_LARGE) { reader.capture(grant, TODAY, ZONE) }
    }

    @Test fun capture_countsCategoryStringsInQuota() = runTest {
        ledger.helper.writableDatabase.execSQL("UPDATE categories SET name = ? WHERE category_key = 'FOOD'", arrayOf("类".repeat(3_000_000)))
        val reader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler))
        expectReadError(AnalysisReadError.SNAPSHOT_TOO_LARGE) { reader.capture(grant, TODAY, ZONE) }
    }

    @Test fun capture_usesLocalDayBoundsAcrossDst() = runTest {
        ledger.add(at = "2026-03-08T04:59:59Z")
        ledger.add(at = "2026-03-08T05:00:00Z")
        ledger.add(at = "2026-03-09T03:59:59Z")
        ledger.add(at = "2026-03-09T04:00:00Z")
        val day = LocalDate.of(2026, 3, 8)
        val reader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler))
        assertEquals(2, reader.capture(DataGrant(DateRange(day, day), false, false), day, ZoneId.of("America/New_York")).records.size)
    }

    @Test fun capture_isImmutableAndIncludesOnlyStoredRelevantBudgets() = runTest {
        ledger.add()
        ledger.helper.writableDatabase.execSQL("INSERT INTO monthly_budgets VALUES ('2026-07', 1), ('2026-08', 2), ('2026-10', 3), ('2026-11', 4)")
        val reader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler))
        val snapshot = reader.capture(grant, TODAY, ZONE)
        ledger.add()
        assertEquals(1, snapshot.records.size)
        assertEquals(mapOf(YearMonth.of(2026, 8) to 2L, YearMonth.of(2026, 10) to 3L), snapshot.storedMonthlyBudgets)
        assertThrows(UnsupportedOperationException::class.java) { (snapshot.records as MutableList).clear() }
        assertThrows(UnsupportedOperationException::class.java) { (snapshot.categories as MutableList).clear() }
        assertThrows(UnsupportedOperationException::class.java) { (snapshot.storedMonthlyBudgets as MutableMap).clear() }
    }

    @Test fun restoreDuringCapture_discardsSnapshot() = runTest {
        ledger.add()
        val clock = ActionClock { ledger.coordinator.beginRestore() }
        val reader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler), clock)
        expectReadError(AnalysisReadError.RESTORING) { reader.capture(grant, TODAY, ZONE) }
        assertFalse(ledger.helper.readableDatabase.inTransaction())
    }

    @Test fun pendingRestore_blocksAnalysisWithoutChangingLegacyReadAdmission() = runTest {
        ledger.coordinator.setDurableRestorePending(true)
        assertNotNull(ledger.coordinator.readTicket())
        val reader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler))
        expectReadError(AnalysisReadError.RESTORING) { reader.capture(grant, TODAY, ZONE) }
    }

    @Test fun cancelledCapture_propagatesAndReleasesReadResources() = runTest {
        ledger.add()
        lateinit var job: Job
        val clock = ActionClock { job.cancel() }
        val reader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler), clock)
        val result = async { reader.capture(grant, TODAY, ZONE) }
        job = result
        try { result.await(); fail("cancelled capture returned a snapshot") } catch (_: CancellationException) { }
        assertFalse(ledger.helper.readableDatabase.inTransaction())
        assertEquals(1, AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler)).capture(grant, TODAY, ZONE).records.size)
    }

    @Test fun capture_doesNotBootstrapMissingDatabase() = runTest {
        ledger.helper.close()
        ledger.context.deleteDatabase("expenses.db")
        val reader = AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, StandardTestDispatcher(testScheduler))
        expectReadError(AnalysisReadError.DATABASE_ERROR) { reader.capture(grant, TODAY, ZONE) }
        assertFalse(ledger.context.getDatabasePath("expenses.db").exists())
    }

    @Test fun helperSnapshotConnection_rejectsWritesAndDoesNotOwnSharedHelper() {
        ledger.helper.withAnalysisReadOnlyDatabase { db ->
            assertTrue(db.isReadOnly)
            assertThrows(SQLiteException::class.java) { db.execSQL("DELETE FROM categories") }
        }
        ledger.add()
        assertTrue(ledger.helper.readableDatabase.isOpen)
    }

    private suspend fun expectReadError(code: AnalysisReadError, action: suspend () -> Unit) {
        try { action(); fail("expected $code") } catch (error: AnalysisReadException) {
            assertEquals(code, error.code)
            assertNull(error.cause)
        }
    }

    private class ActionClock(private val action: () -> Unit) : Clock() {
        override fun getZone(): ZoneId = ZONE
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant { action(); return Instant.parse("2026-10-22T12:00:00Z") }
    }
}
