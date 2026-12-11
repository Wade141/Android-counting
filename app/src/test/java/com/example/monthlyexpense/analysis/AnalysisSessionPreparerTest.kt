package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.data.api.SnapshotReader
import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.prompt.api.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.session.*
import com.example.monthlyexpense.analysis.tools.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class AnalysisSessionPreparerTest {
    private val grant=DataGrant(QueryFixtures.range,false,false)
    private val reader=object:SnapshotReader {
        override suspend fun capture(grant:DataGrant,today:LocalDate,zoneId:ZoneId)=QueryFixtures.snapshot(grant=grant)
    }
    private val prompt=object:PromptComposer {
        override fun build(context:SessionPromptContext,userPrompt:String)="synthetic prompt"
        override fun validateUserPrompt(text:String)=PromptValidation.Valid
    }
    @Test fun preparerUsesFixedSnapshotContextAndReleasesToolsWhenModelOpenFails() = runTest {
        val tools=CountingTools(); var captures=0; var prompts=0
        val reader=object:SnapshotReader { override suspend fun capture(grant:DataGrant,today:LocalDate,zoneId:ZoneId):AnalysisSnapshot {
            captures++; assertEquals(QueryFixtures.today,today); assertEquals(ZoneOffset.UTC,zoneId); return QueryFixtures.snapshot(grant=grant)
        } }
        val prompt=object:PromptComposer {
            override fun build(context:SessionPromptContext,userPrompt:String):String { prompts++; assertFalse(context.allowNotes); assertEquals("preference",userPrompt); return "composed" }
            override fun validateUserPrompt(text:String)=PromptValidation.Valid
        }
        val factory=object:CloudModelFactory { override fun open(profile:com.example.monthlyexpense.analysis.settings.api.ModelProfile,systemPrompt:String,tools:List<ToolDefinition>):CloudModelSession {
            assertEquals("composed",systemPrompt); throw IllegalStateException("private")
        } }
        val binding=object:ToolSessionFactory { override fun bind(snapshot:AnalysisSnapshot)=tools }
        val preparer=DefaultSessionPreparer(reader,factory,binding,prompt,agentClock)
        assertEquals(0,captures)
        try { preparer.prepare(TestSettings().selectedValue,DataGrant(QueryFixtures.range,false,false)); fail() } catch(_:Exception) {}
        assertEquals(1,captures); assertEquals(1,prompts); assertEquals(1,tools.closed)
    }

    @Test fun cleanupFailureCannotReplaceCancellationAfterModelCreation() = runTest {
        var modelClosed=0; val tools=CountingTools()
        val outcome=supervisorScope {
            async {
                val current=currentCoroutineContext()[Job]!!
                val factory=object:CloudModelFactory {
                    override fun open(profile:com.example.monthlyexpense.analysis.settings.api.ModelProfile,systemPrompt:String,tools:List<ToolDefinition>):CloudModelSession {
                        current.cancel(CancellationException("explicit cancel"))
                        return object:CloudModelSession {
                            override suspend fun generate(inputs:List<ModelInput>)=answer()
                            override fun close() { modelClosed++; throw IllegalStateException("private cleanup") }
                        }
                    }
                }
                val preparer=DefaultSessionPreparer(reader,factory,object:ToolSessionFactory {
                    override fun bind(snapshot:AnalysisSnapshot)=tools
                },prompt,agentClock)
                preparer.prepare(TestSettings().selectedValue,grant)
            }.let { child -> try { child.await(); null } catch(error:Exception) { error } }
        }
        assertTrue(outcome.toString(),outcome is CancellationException)
        assertEquals(1,modelClosed); assertEquals(1,tools.closed)
    }

    @Test fun successTransfersOwnershipAndEachEarlierStageFailureStopsLaterStages() = runTest {
        for(failAt in listOf("capture","prompt","bind","none")) {
            var captures=0; var prompts=0; var binds=0; var opens=0
            val model=ScriptModel { answer() }; val tools=CountingTools()
            val p=DefaultSessionPreparer(object:SnapshotReader {
                override suspend fun capture(grant:DataGrant,today:LocalDate,zoneId:ZoneId):AnalysisSnapshot {
                    captures++; check(failAt!="capture"); return QueryFixtures.snapshot(grant=grant)
                }
            }, object:CloudModelFactory {
                override fun open(profile:com.example.monthlyexpense.analysis.settings.api.ModelProfile,systemPrompt:String,tools:List<ToolDefinition>):CloudModelSession { opens++; return model }
            }, object:ToolSessionFactory {
                override fun bind(snapshot:AnalysisSnapshot):ToolSession { binds++; check(failAt!="bind"); return tools }
            }, object:PromptComposer {
                override fun build(context:SessionPromptContext,userPrompt:String):String { prompts++; check(failAt!="prompt"); return "prompt" }
                override fun validateUserPrompt(text:String)=PromptValidation.Valid
            },agentClock)
            assertEquals(0,captures+prompts+binds+opens)
            try {
                val result=p.prepare(TestSettings().selectedValue,grant)
                assertEquals("none",failAt); assertEquals(0,model.closed+tools.closed)
                assertEquals("snapshot",result.displayInfo.snapshotId); result.release()
                assertEquals(1,model.closed); assertEquals(1,tools.closed)
            } catch(_:IllegalStateException) { assertNotEquals("none",failAt) }
            assertEquals(if(failAt=="none") 1 else 0,opens)
            assertEquals(if(failAt=="capture") 0 else 1,prompts)
            assertEquals(if(failAt in listOf("capture","prompt")) 0 else 1,binds)
        }
    }
}
