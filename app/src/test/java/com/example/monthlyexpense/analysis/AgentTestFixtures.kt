package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.data.api.*
import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.runtime.api.*
import com.example.monthlyexpense.analysis.session.*
import com.example.monthlyexpense.analysis.session.api.*
import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.tools.api.*
import kotlinx.coroutines.flow.*
import java.time.*

internal val agentClock: Clock = Clock.fixed(Instant.parse("2026-10-22T12:00:00Z"), ZoneOffset.UTC)
internal class ScriptModel(var reply: suspend (List<ModelInput>) -> ModelTurn) : CloudModelSession {
    val inputs = mutableListOf<List<ModelInput>>()
    var closed = 0
    override suspend fun generate(inputs: List<ModelInput>): ModelTurn { this.inputs += inputs; return reply(inputs) }
    override fun close() { closed++ }
}
internal fun answer(text: String = "done") = ModelTurn(text, emptyList(), null, ModelFinish.COMPLETE)
internal fun calls(vararg calls: ToolCall) = ModelTurn("checking", calls.toList(), null, ModelFinish.TOOL_CALLS)
internal class CountingTools(var action: suspend (ToolCall) -> ToolResult = { ToolResult(it.callId,"{}",null,ToolResultStatus.SUCCESS) }) : ToolSession {
    var count = 0; @Volatile var closed = 0; val turns = mutableListOf<String>()
    override val definitions = listOf(echoTool)
    override fun callIdentity(call: ToolCall) = call.name + ":" + call.argumentsJson
    override fun beginTurn(runId: String) { turns += runId }
    override suspend fun execute(call: ToolCall): ToolResult { count++; return action(call) }
    override fun close() { closed++ }
}
internal class TestGuard : SessionGuard {
    var current = true; var commits = 0; var rejectCommit = false
    var version = LedgerDataVersion(0,0,QueryFixtures.today,"Z")
    override fun dataVersion() = version
    override suspend fun isCurrent(token: SessionToken) = current
    override fun commitIfCurrent(token: SessionToken, action: () -> Unit): Boolean {
        commits++; if (!current || rejectCommit) return false; action(); return true
    }
    override val invalidations = MutableSharedFlow<LedgerInvalidation>(extraBufferCapacity = 8)
}
internal class TestSettings : SettingsReadPort {
    var profile=modelProfile()
    val selectedValue get() = SelectedAnalysisSettings(profile,"preference",revision)
    var revision = 1L
    override val state = MutableStateFlow<SettingsState>(SettingsState.Ready(AnalysisSettings(listOf(modelProfile()),"profile","preference",true),1,setOf("profile")))
    override suspend fun selected() = selectedValue
    fun change(newProfile:ModelProfile=profile) {
        profile=newProfile; revision++
        state.value=SettingsState.Ready(AnalysisSettings(listOf(profile),"profile","preference",true),revision,setOf("profile"))
    }
}
internal fun prepared(model: CloudModelSession, tools: ToolSession = CountingTools(), id: String = "snapshot") = PreparedSession(
    SessionToken(id,"book",0), SessionDisplayInfo(id, Instant.EPOCH,QueryFixtures.range,"Synthetic","https://example.test"),model,tools)
