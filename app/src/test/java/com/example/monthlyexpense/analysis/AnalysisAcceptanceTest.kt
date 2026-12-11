package com.example.monthlyexpense.analysis

import android.app.Application
import com.example.monthlyexpense.analysis.data.AnalysisSnapshotReader
import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.engine.DefaultAnalysisQueryFactory
import com.example.monthlyexpense.analysis.prompt.AnalysisPromptBuilder
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.runtime.*
import com.example.monthlyexpense.analysis.session.*
import com.example.monthlyexpense.analysis.session.api.*
import com.example.monthlyexpense.analysis.settings.api.ModelProfile
import com.example.monthlyexpense.analysis.tools.DefaultToolSessionFactory
import com.example.monthlyexpense.analysis.tools.api.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** Synthetic SQLite -> snapshot -> preparer -> runtime/tools -> session's card DTOs.
 * The model is scripted: this verifies integration, not a vendor's reasoning quality. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisAcceptanceTest {
    @Test fun fourQuestionsProduceExactCardsWithoutLedgerWritesOrNoteDisclosure() = runTest {
        for(protocol in com.example.monthlyexpense.analysis.settings.api.ApiProtocol.entries) AnalysisTestLedger().use { ledger ->
            ledger.add(at = "2026-09-10T12:00:00Z", archived = true, name = "previous")
            ledger.add(name = "regular")
            ledger.add(at = "2026-10-11T12:00:00Z", name = "large", special = true)
            ledger.helper.writableDatabase.execSQL("UPDATE expenses SET amount_cents=5000 WHERE name='large'")
            ledger.helper.writableDatabase.execSQL("INSERT INTO monthly_budgets VALUES('2026-10',10000)")
            val before = ledger.businessRows()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val queries = listOf(
                "本月总支出" to ToolCall("sum", "summarize_expenses", """{"scope":"ALL","filter":{"startDate":"2026-10-01","endDate":"2026-10-22"}}"""),
                "上月同期比较" to ToolCall("compare", "compare_periods", """{"scope":"ALL"}"""),
                "预算剩余" to ToolCall("budget", "get_budget_status", """{"month":"2026-10"}"""),
                "最大几笔（完整明细核对）" to ToolCall("details", "search_expenses", """{"scope":"ALL"}"""),
            )
            var turn = 0
            var requests=0
            val transport=FakeModelTransport { body ->
                assertFalse("protocol=${protocol.name}", body.contains("private note"))
                val json=org.json.JSONObject(body)
                val items=json.getJSONArray(if(protocol==com.example.monthlyexpense.analysis.settings.api.ApiProtocol.RESPONSES) "input" else "messages")
                val last=items.getJSONObject(items.length()-1)
                if(requests++ % 2==0) {
                    assertEquals("protocol=${protocol.name}", queries[turn].first,last.getString("content"))
                    val call=queries[turn].second
                    val args=org.json.JSONObject.quote(call.argumentsJson)
                    when(protocol) {
                        com.example.monthlyexpense.analysis.settings.api.ApiProtocol.RESPONSES ->
                            """{"status":"completed","output":[{"type":"function_call","call_id":"${call.callId}","name":"${call.name}","arguments":$args}]}"""
                        com.example.monthlyexpense.analysis.settings.api.ApiProtocol.CHAT_COMPLETIONS ->
                            """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","tool_calls":[{"id":"${call.callId}","type":"function","function":{"name":"${call.name}","arguments":$args}}]}}]}"""
                        com.example.monthlyexpense.analysis.settings.api.ApiProtocol.ANTHROPIC_MESSAGES ->
                            """{"type":"message","role":"assistant","content":[{"type":"tool_use","id":"${call.callId}","name":"${call.name}","input":${call.argumentsJson}}],"stop_reason":"tool_use"}"""
                    }
                } else {
                    val id=when(protocol) {
                        com.example.monthlyexpense.analysis.settings.api.ApiProtocol.RESPONSES -> last.getString("call_id")
                        com.example.monthlyexpense.analysis.settings.api.ApiProtocol.CHAT_COMPLETIONS -> last.getString("tool_call_id")
                        com.example.monthlyexpense.analysis.settings.api.ApiProtocol.ANTHROPIC_MESSAGES -> last.getJSONArray("content").getJSONObject(0).getString("tool_use_id")
                    }
                    assertEquals("protocol=${protocol.name}", queries[turn].second.callId,id)
                    turn++
                    when(protocol) {
                        com.example.monthlyexpense.analysis.settings.api.ApiProtocol.RESPONSES -> responsesText("已核对 [E$turn]")
                        com.example.monthlyexpense.analysis.settings.api.ApiProtocol.CHAT_COMPLETIONS -> chatText("已核对 [E$turn]")
                        com.example.monthlyexpense.analysis.settings.api.ApiProtocol.ANTHROPIC_MESSAGES -> messagesText("已核对 [E$turn]")
                    }
                }
            }
            val models=com.example.monthlyexpense.analysis.provider.DefaultCloudModelFactory(transport)
            val settings=TestSettings().apply { change(modelProfile(protocol)) }
            val preparer = DefaultSessionPreparer(
                AnalysisSnapshotReader(ledger.helper, ledger.coordinator, ledger.budget, dispatcher, agentClock),
                models, DefaultToolSessionFactory(DefaultAnalysisQueryFactory(), dispatcher), AnalysisPromptBuilder(), agentClock)
            val controller = AnalysisSessionController(preparer, TestGuard(), settings, AnalysisAgentRuntime(RunLimits(), agentClock))
            controller.activate(backgroundScope)
            try {
                assertEquals("protocol=${protocol.name}", SessionCommandResult.Accepted, controller.startNewSession(DataGrant(QueryFixtures.range, true, false)))
                runCurrent()
                queries.forEach { (question, _) ->
                    assertEquals("protocol=${protocol.name}", SessionCommandResult.Accepted, controller.send(question))
                    runCurrent()
                    assertEquals("protocol=${protocol.name}", AnalysisSessionStatus.Completed, controller.state.value.status)
                }
                val cards = controller.state.value.evidence.map { it.payload }
                assertEquals("protocol=${protocol.name}", 4, cards.size)
                assertEquals("protocol=${protocol.name}", 6234L, (cards[0] as EvidencePayload.Summary).result.totalCents)
                val comparison = (cards[1] as EvidencePayload.Comparison).result
                assertEquals("protocol=${protocol.name}", 1234L, comparison.summaryB.totalCents)
                assertEquals("protocol=${protocol.name}", 5000L, comparison.deltaCents)
                val budget = (cards[2] as EvidencePayload.Budget).result
                assertEquals("protocol=${protocol.name}", 8766L, budget.remainingCents)
                assertEquals("protocol=${protocol.name}", 5000L, budget.specialTotalCents)
                val page = cards[3] as EvidencePayload.ExpensePage
                assertNull("protocol=${protocol.name}", page.nextCursor) // Only a complete page permits a global maximum conclusion.
                assertEquals("protocol=${protocol.name}", 3, page.items.size)
                assertEquals("protocol=${protocol.name}", 5000L, page.items.maxOf { it.amountCents })
                assertTrue("protocol=${protocol.name}", page.items.all { it.note == null })
                assertEquals("protocol=${protocol.name}", 4, controller.state.value.messages.count { it.role == DisplayRole.ASSISTANT })
                assertEquals("protocol=${protocol.name}", 8, requests)
                assertEquals("protocol=${protocol.name}", before, ledger.businessRows())
            } finally { controller.close() }
            assertTrue("protocol=${protocol.name}", controller.state.value.messages.isEmpty())
        }
    }
}
