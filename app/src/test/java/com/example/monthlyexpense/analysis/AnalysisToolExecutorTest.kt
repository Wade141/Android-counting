package com.example.monthlyexpense.analysis

import android.app.Application
import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.engine.DefaultAnalysisQueryFactory
import com.example.monthlyexpense.analysis.engine.api.AnalysisQueryFactory
import com.example.monthlyexpense.analysis.engine.api.ExpenseAnalysisQueries
import com.example.monthlyexpense.analysis.tools.DefaultToolSessionFactory
import com.example.monthlyexpense.analysis.tools.api.*
import com.example.monthlyexpense.analysis.QueryFixtures.snapshot
import com.example.monthlyexpense.analysis.QueryFixtures.expense
import com.example.monthlyexpense.analysis.QueryFixtures.range
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AnalysisToolExecutorTest {
    private fun session(s: AnalysisSnapshot = snapshot()): ToolSession = DefaultToolSessionFactory(DefaultAnalysisQueryFactory()).bind(s).also { it.beginTurn("turn1") }
    private suspend fun ToolSession.call(name: String, args: String = "{}") = execute(ToolCall("call", name, args))
    private fun error(result: ToolResult, code: String) { assertNull(result.evidence); assertEquals(code, JSONObject(result.contentJson).getJSONObject("error").getString("code")) }
    @Test fun summaryOnly_rejectsDetailsAndMerchantGroupsAndOmitsNotes() = runTest {
        val limited = session(snapshot(grant = DataGrant(range, false, false)))
        error(limited.call("search_expenses", "{\"scope\":\"ALL\"}"), "PERMISSION_DENIED")
        error(limited.call("summarize_expenses", "{\"scope\":\"ALL\",\"groupBy\":\"MERCHANT\"}"), "PERMISSION_DENIED")
        val result = session().call("search_expenses", "{\"scope\":\"ALL\"}")
        assertNotNull(result.evidence); assertFalse(result.contentJson.contains("private")); assertFalse(result.contentJson.contains("\"note\""))
        val payload = result.evidence!!.payload as EvidencePayload.ExpensePage
        assertNull(payload.items.first().note)
        assertEquals("snapshot", payload.metadata.snapshotId)
    }
    @Test fun argumentsAndUnknownTools_failWithControlledErrors() = runTest {
        val tool = session()
        for (args in listOf("{}", "{\"scope\":2}", "{\"scope\":\"ALL\",\"sql\":\"delete\"}",
            "{\"scope\":\"ALL\",\"filter\":{\"minAmountCents\":1.5}}", "{\"scope\":\"ALL\",\"filter\":{\"sources\":[\"UNKNOWN\"]}}")) {
            error(tool.call("summarize_expenses", args), "INVALID_ARGUMENT")
        }
        error(tool.call("summarize_expenses", "{\"scope\":\"ALL\",\"filter\":{\"startDate\":\"2020-01-01\"}}"), "OUT_OF_SCOPE")
        error(tool.call("deleteExpense"), "UNKNOWN_TOOL")
        error(tool.call("get_budget_status", "{\"month\":\"2026-08\"}"), "RANGE_INCOMPLETE")
    }
    @Test fun paginationBindsCursorToSnapshotFilterAndTurnDisclosure() = runTest {
        val snap = snapshot((1L..201L).map { expense(it, 100) })
        val tool = session(snap)
        var result = tool.call("search_expenses", "{\"scope\":\"ALL\"}")
        val firstCursor = (result.evidence!!.payload as EvidencePayload.ExpensePage).nextCursor!!
        error(session(snapshot(snap.records, id = "other")).call("search_expenses", "{\"scope\":\"ALL\",\"cursor\":\"$firstCursor\"}"), "INVALID_CURSOR")
        error(tool.call("search_expenses", "{\"scope\":\"REGULAR\",\"cursor\":\"$firstCursor\"}"), "INVALID_CURSOR")
        repeat(3) {
            val cursor = (result.evidence!!.payload as EvidencePayload.ExpensePage).nextCursor!!
            result = tool.call("search_expenses", "{\"scope\":\"ALL\",\"cursor\":\"$cursor\"}")
        }
        val cursor = (result.evidence!!.payload as EvidencePayload.ExpensePage).nextCursor!!
        assertThrows(ToolSessionException::class.java) { tool.beginTurn("turn1") }
        error(tool.call("search_expenses", "{\"scope\":\"ALL\",\"cursor\":\"$cursor\"}"), "LIMIT_EXCEEDED")
        tool.beginTurn("turn2")
        assertEquals(1, (tool.call("search_expenses", "{\"scope\":\"ALL\",\"cursor\":\"$cursor\"}").evidence!!.payload as EvidencePayload.ExpensePage).items.size)
        assertThrows(ToolSessionException::class.java) { tool.beginTurn("turn1") }
    }
    @Test fun oversizedOutput_isErrorWithoutEvidenceAndDoesNotSpendDisclosure() = runTest {
        val tool = session(snapshot(listOf(expense(name = "密".repeat(23000))) + (2L..201L).map { expense(it, name = "safe") }))
        error(tool.call("search_expenses", "{\"scope\":\"ALL\",\"filter\":{\"keyword\":\"密\"}}"), "LIMIT_EXCEEDED")
        repeat(4) { assertNotNull(tool.call("search_expenses", "{\"scope\":\"ALL\",\"filter\":{\"keyword\":\"safe\"}}").evidence) }
    }
    @Test fun allSixTools_produceTypedEvidenceAndCompleteMetadata() = runTest {
        val tool = session()
        val inputs = mapOf("get_ledger_context" to "{}", "summarize_expenses" to "{\"scope\":\"ALL\"}",
            "get_spending_trend" to "{\"scope\":\"ALL\",\"bucket\":\"MONTH\"}",
            "compare_periods" to "{\"scope\":\"ALL\"}", "get_budget_status" to "{\"month\":\"2026-10\"}",
            "search_expenses" to "{\"scope\":\"ALL\"}")
        val evidence = inputs.map { (name, args) -> tool.call(name, args).also {
            assertNotNull(name + it.contentJson, it.evidence)
            val json = JSONObject(it.contentJson)
            assertEquals("CNY", json.getJSONObject("metadata").getString("currency"))
            assertTrue(json.getJSONObject("metadata").getBoolean("complete"))
        }.evidence!! }
        assertEquals(6, evidence.map { it.id }.distinct().size)
        tool.close(); tool.close()
        try { tool.call("get_ledger_context"); fail("closed session executed") } catch (e: ToolSessionException) { assertEquals(ToolSessionError.CLOSED, e.code) }
    }
    @Test fun defaultComparison_clampsPreviousMonthAndReportsUnequalDayCounts() = runTest {
        val day = java.time.LocalDate.of(2026, 3, 31)
        val tool = session(snapshot(emptyList(), DataGrant(DateRange(java.time.LocalDate.of(2026, 2, 1), day), false, false), day))
        val result = tool.call("compare_periods", "{\"scope\":\"ALL\"}").evidence!!.payload as EvidencePayload.Comparison
        assertEquals(java.time.LocalDate.of(2026, 2, 28), result.result.periodB.endInclusive)
        assertEquals(31L, result.result.daysA); assertEquals(28L, result.result.daysB)
        assertEquals(listOf(result.result.periodA, result.result.periodB), result.metadata.filters.map { it.range })
    }
    @Test fun queryBindingFailure_isSanitizedAndCancellationIsPropagated() = runTest {
        val factory = object : AnalysisQueryFactory {
            override fun bind(snapshot: AnalysisSnapshot, checkActive: () -> Unit): ExpenseAnalysisQueries = throw IllegalStateException("SECRET_LEDGER_PATH")
        }
        val tool = DefaultToolSessionFactory(factory).bind(snapshot()).also { it.beginTurn("turn") }
        val failure = tool.call("get_ledger_context")
        error(failure, "INTERNAL_ERROR"); assertFalse(failure.contentJson.contains("SECRET_LEDGER_PATH"))
        val cancelled = object : AnalysisQueryFactory {
            override fun bind(snapshot: AnalysisSnapshot, checkActive: () -> Unit): ExpenseAnalysisQueries = throw CancellationException("cancel")
        }
        val cancellationSession = DefaultToolSessionFactory(cancelled).bind(snapshot()).also { it.beginTurn("turn") }
        try { cancellationSession.call("get_ledger_context"); fail("Cancellation became a tool error") } catch (_: CancellationException) { }
    }
    @Test fun queuedExecution_blocksTurnResetAndCancellationReleasesAdmission() = runTest {
        val tool = DefaultToolSessionFactory(DefaultAnalysisQueryFactory(), StandardTestDispatcher(testScheduler)).bind(snapshot())
        tool.beginTurn("first")
        val pending = launch(start = CoroutineStart.UNDISPATCHED) { tool.call("get_ledger_context") }
        assertThrows(ToolSessionException::class.java) { tool.beginTurn("second") }
        pending.cancel(); pending.join()
        tool.beginTurn("second")
        assertNotNull(tool.call("get_ledger_context").evidence)
    }
    @Test fun filteredEvidence_carriesQueryCriteriaAlongsideTheNumbers() = runTest {
        val result = session().call("summarize_expenses", "{\"scope\":\"ALL\",\"filter\":{\"keyword\":\"Lunch\",\"categoryKeys\":[\"food\"],\"minAmountCents\":11000}}")
        val metadata = JSONObject(result.contentJson).getJSONObject("metadata")
        assertTrue("Card metadata lost its filter", metadata.has("filters"))
        val filter = metadata.getJSONArray("filters").getJSONObject(0)
        assertEquals("Lunch", filter.getString("keyword"))
        assertEquals("food", filter.getJSONArray("categoryKeys").getString(0))
        assertEquals(11000L, filter.getLong("minAmountCents"))
        val typed = result.evidence!!.payload.metadata.filters.single()
        assertEquals("Lunch", typed.keyword); assertEquals(setOf("food"), typed.categoryKeys)
        assertEquals(11000L, typed.minAmountCents)
        assertThrows(UnsupportedOperationException::class.java) { (typed.categoryKeys as MutableSet).clear() }
        assertThrows(UnsupportedOperationException::class.java) { (result.evidence!!.payload.metadata.filters as MutableList).clear() }
    }
}
