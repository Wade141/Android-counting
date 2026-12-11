package com.example.monthlyexpense.analysis

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.monthlyexpense.analysis.storage.*
import com.example.monthlyexpense.analysis.settings.*
import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.security.*
import com.example.monthlyexpense.analysis.prompt.AnalysisPromptBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import com.example.monthlyexpense.analysis.session.*
import com.example.monthlyexpense.analysis.session.api.*
import com.example.monthlyexpense.analysis.domain.DataGrant
import com.example.monthlyexpense.analysis.runtime.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class ProtocolMigrationStorageTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun protocolAndAuthenticationChangesInvalidateSessionWithoutReplacingKey() = runTest {
        val f=Fixture(); f.seed(); val cipher=f.storage.readCredentials()!!
        val settings=f.controller(); settings.initialize()
        for(next in listOf(
            settings.selected()!!.profile.copy(protocol=ApiProtocol.ANTHROPIC_MESSAGES),
            settings.selected()!!.profile.copy(protocol=ApiProtocol.ANTHROPIC_MESSAGES,authScheme=ApiAuthScheme.X_API_KEY))) {
            val model=ScriptModel { kotlinx.coroutines.awaitCancellation() }
            val session=AnalysisSessionController(SessionPreparer { _,_->prepared(model) },TestGuard(),settings,
                AnalysisAgentRuntime(RunLimits(),agentClock))
            session.activate(backgroundScope)
            session.startNewSession(DataGrant(QueryFixtures.range,false,false))
            session.send("pending"); runCurrent()
            val before=settings.selected()!!.revision
            assertEquals(SettingsSaveResult.Saved,settings.saveProfile(next,null)); runCurrent()
            assertTrue(settings.selected()!!.revision>before)
            assertEquals(AnalysisSessionStatus.DataChanged,session.state.value.status)
            assertEquals(1,model.closed)
            assertArrayEquals(cipher,f.storage.readCredentials())
            session.close()
        }
        f.file.delete()
    }
    private class Fixture {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val file=File(context.noBackupFilesDir,"migration-${UUID.randomUUID()}")
        var failReplace=false
        var failSync=false
        val disk=AndroidAtomicFileOperations()
        val storage=AtomicAnalysisStorage(file,object:AtomicFileOperations by disk {
            override fun replace(staging:File,destination:File) {
                if(failReplace) throw IOException("synthetic")
                disk.replace(staging,destination)
            }
            override fun syncDirectory(directory:File) {
                if(failSync) throw IOException("synthetic")
                check(directory.isDirectory)
            }
        })
        val key=KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val vault=ApiKeyVault(storage,CipherKeyProvider { key })
        val store=AnalysisSettingsStore(storage)
        fun controller()=AnalysisSettingsController(store,vault,vault,AnalysisPromptBuilder(),storage)
        suspend fun seed() { storage.commit { storage.writeSettings(legacySettings()); vault.put("p","https://example.com","synthetic-migration-key") } }
    }
    @Test fun initializeDoesNotWriteOrDecryptAndExplicitUnchangedSavePreservesCiphertext() = runTest {
        val f=Fixture(); f.seed()
        val original=f.file.readBytes(); val cipher=f.storage.readCredentials()!!
        val unavailable=ApiKeyVault(f.storage,CipherKeyProvider { error("must not decrypt on initialization") })
        val readOnly=AnalysisSettingsController(f.store,unavailable,unavailable,AnalysisPromptBuilder(),f.storage)
        readOnly.initialize(); assertTrue(readOnly.state.value is SettingsState.Ready)
        assertArrayEquals(original,f.file.readBytes())
        val controller=f.controller(); controller.initialize()
        val profile=controller.selected()!!.profile
        assertEquals(SettingsSaveResult.Saved,controller.saveProfile(profile,null))
        assertEquals(2,JSONObject(f.storage.readSettings()!!.toString(Charsets.UTF_8)).getInt("version"))
        assertArrayEquals(cipher,f.storage.readCredentials())
        assertEquals("synthetic-migration-key",f.vault.read(profile.id,profile.origin))
        assertEquals(profile, f.store.load().profiles.single())
        f.file.delete()
    }
    @Test fun migrationRollbackPreservesBothDocumentsOnCancellationOrFailedReplacement() = runTest {
        val f=Fixture(); f.seed(); val original=f.file.readBytes()
        try { f.storage.commit { f.store.save(f.store.load()); throw CancellationException() }; fail() }
        catch (_:CancellationException) { }
        assertArrayEquals(original,f.file.readBytes())
        val controller=f.controller(); controller.initialize(); val before=controller.state.value
        f.failReplace=true
        assertEquals(SettingsSaveResult.StorageFailed,controller.savePrompt("changed"))
        assertEquals(before,controller.state.value); assertArrayEquals(original,f.file.readBytes())
        f.file.delete()
    }
    @Test fun uncertainMigrationCommitClosesReadyStateAndRetainsDecryptableCredential() = runTest {
        val f=Fixture(); f.seed(); val cipher=f.storage.readCredentials()!!
        val controller=f.controller(); controller.initialize(); f.failSync=true
        assertEquals(SettingsSaveResult.StorageFailed,controller.savePrompt("changed"))
        assertTrue(controller.state.value is SettingsState.Failed)
        f.failSync=false
        assertArrayEquals(cipher,f.storage.readCredentials())
        assertEquals("synthetic-migration-key",f.vault.read("p","https://example.com"))
        assertEquals("changed",f.store.load().userPrompt)
        f.file.delete()
    }
}
