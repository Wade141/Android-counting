package com.example.monthlyexpense.analysis

import android.app.Application
import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.engine.DefaultAnalysisQueryFactory
import com.example.monthlyexpense.analysis.engine.api.*
import com.example.monthlyexpense.analysis.tools.*
import com.example.monthlyexpense.analysis.tools.api.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.YearMonth
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AnalysisToolRegistryTest {
    @Test fun registry_rejectsDuplicateNamesAndHidesUnapprovedSearch() {
        val standard = AnalysisToolRegistry.standard()
        val handler = standard.find("get_ledger_context")!!
        assertThrows(IllegalArgumentException::class.java) { AnalysisToolRegistry(listOf(handler, handler)) }
        val definitions = standard.definitions(QueryFixtures.snapshot().grant.copy(allowDetails = false))
        assertEquals(5, definitions.size); assertFalse(definitions.any { it.name == "search_expenses" })
    }
    @Test fun comparisonSchema_keepsDateFieldsInPeriodsOnly() {
        val schema = JSONObject(AnalysisToolRegistry.standard().find("compare_periods")!!.definition.parametersJson)
        val properties = schema.getJSONObject("properties")
        assertTrue(properties.getJSONObject("periodA").getJSONObject("properties").has("startDate"))
        assertFalse(properties.getJSONObject("filter").getJSONObject("properties").has("startDate"))
        assertFalse(properties.getJSONObject("filter").getJSONObject("properties").has("endDate"))
    }
    @Test fun seventhTool_requiresOnlyRegistrationAndNoExecutorBranch() = runTest {
        val standard = AnalysisToolRegistry.standard()
        val snap = QueryFixtures.snapshot()
        val handlers = standard.definitions(snap.grant).map { standard.find(it.name)!! }
        val seventh = object : AnalysisToolHandler {
            override val definition = ToolDefinition("test_seventh", "Test extension", "{\"type\":\"object\"}")
            override fun prepare(arguments: ToolArguments, context: ToolExecutionContext): PreparedTool {
                arguments.only()
                return PreparedTool { EvidencePayload.Summary(context.metadata(context.grant.range, ExpenseScope.ALL, 1),
                    GroupBy.NONE, SummaryResult(1, 789, emptyList())) }
            }
        }
        val registry = AnalysisToolRegistry(handlers + seventh)
        val session = DefaultToolSessionFactory(DefaultAnalysisQueryFactory(), registry = registry).bind(snap)
        session.beginTurn("turn")
        val result = session.execute(ToolCall("7", "test_seventh", "{}"))
        assertEquals(789L, (result.evidence!!.payload as EvidencePayload.Summary).result.totalCents)
        assertEquals(7, session.definitions.size)
    }
    @Test fun tools_useQueryPortAndPreserveMappedArguments() = runTest {
        val received = mutableListOf<Triple<AnalysisFilter, ExpenseScope, GroupBy>>()
        val fake = object : ExpenseAnalysisQueries {
            override fun summarize(filter: AnalysisFilter, scope: ExpenseScope, groupBy: GroupBy): SummaryResult {
                received += Triple(filter, scope, groupBy)
                return SummaryResult(7, 12345, emptyList())
            }
            override fun trend(filter: AnalysisFilter, scope: ExpenseScope, bucket: TrendBucket): TrendResult = error("unexpected trend")
            override fun compare(filterA: AnalysisFilter, filterB: AnalysisFilter, scope: ExpenseScope): ComparisonResult = error("unexpected compare")
            override fun budget(month: YearMonth): BudgetResult = error("unexpected budget")
            override fun search(filter: AnalysisFilter, scope: ExpenseScope, offset: Int, limit: Int): SearchResult = error("unexpected search")
        }
        val factory = object : AnalysisQueryFactory {
            override fun bind(snapshot: AnalysisSnapshot, checkActive: () -> Unit): ExpenseAnalysisQueries = fake
        }
        val session = DefaultToolSessionFactory(factory).bind(QueryFixtures.snapshot())
        session.beginTurn("turn")
        val result = session.execute(ToolCall("id", "summarize_expenses", "{\"scope\":\"SPECIAL\",\"groupBy\":\"CATEGORY\",\"filter\":{\"keyword\":\"%_\",\"minAmountCents\":123}}"))
        assertEquals(12345L, (result.evidence!!.payload as EvidencePayload.Summary).result.totalCents)
        assertEquals("%_", received.single().first.keyword)
        assertEquals(123L, received.single().first.minAmountCents)
        assertEquals(ExpenseScope.SPECIAL, received.single().second)
        assertEquals(GroupBy.CATEGORY, received.single().third)
    }
}
