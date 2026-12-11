package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.storage.*
import com.example.monthlyexpense.analysis.settings.*
import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.prompt.AnalysisPromptBuilder
import com.example.monthlyexpense.analysis.security.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.nio.file.Files
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PrivateDocumentDurabilityTest {
    private val folder = Files.createTempDirectory("analysis-durability-").toFile()
    private val file = File(folder, "private.bin")
    private val operations = RecordingOperations()
    private val storage = AtomicAnalysisStorage(file, operations)
    private val settings = AnalysisSettingsStore(storage)
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val vault = ApiKeyVault(storage, CipherKeyProvider { key })
    private val controller = AnalysisSettingsController(settings, vault, vault, AnalysisPromptBuilder(), storage)
    private val profile = ModelProfile("p", "P", ApiProtocol.RESPONSES, "https://example.com/v1", "m", 0)

    @Test fun successRequiresFileSyncThenRenameThenDirectorySync() = runTest {
        assertEquals(SettingsSaveResult.Saved, controller.saveProfile(profile, "old-key"))
        assertEquals(listOf("writeAndSync", "replace", "syncDirectory"), operations.events)
        assertEquals("old-key", vault.read("p", "https://example.com"))
    }
    @Test fun directorySyncFailure_afterRenameDisablesSettingsUntilExplicitRecovery() = runTest {
        controller.saveProfile(profile, "old")
        controller.activateProfile("p"); controller.setEnabled(true)
        val previousRevision = (controller.state.value as SettingsState.Ready).revision
        operations.failSync = true
        assertEquals(SettingsSaveResult.StorageFailed, controller.saveProfile(profile, "new"))
        assertTrue(controller.state.value is SettingsState.Failed)
        try { controller.selected(); fail() } catch (_: SettingsReadException) { }
        assertEquals("new", vault.read("p", "https://example.com"))
        operations.failSync = false
        assertEquals(SettingsSaveResult.Saved, controller.clearAll())
        assertTrue((controller.state.value as SettingsState.Ready).revision > previousRevision)
        assertTrue(vault.savedProfileIds().isEmpty())
    }
    @Test fun renameFailure_keepsOldConfigurationAndKey() = runTest {
        controller.saveProfile(profile, "old")
        val previous = controller.state.value
        operations.failReplace = true
        assertEquals(SettingsSaveResult.StorageFailed, controller.saveProfile(profile.copy(modelId = "new-model"), "new"))
        assertEquals(previous, controller.state.value)
        assertEquals("old", vault.read("p", "https://example.com"))
        assertEquals("m", settings.load().profiles.single().modelId)
    }
    @Test fun clearAllRemovesAnInterruptedStagingDocument() = runTest {
        controller.saveProfile(profile, "old")
        val pending = File(folder, "private.bin.pending").apply { writeText("aborted-private-prompt") }
        assertEquals(SettingsSaveResult.Saved, controller.clearAll())
        assertFalse(pending.exists())
        assertTrue(vault.savedProfileIds().isEmpty())
    }
    private inner class RecordingOperations : AtomicFileOperations {
        private val delegate = AndroidAtomicFileOperations()
        val events = mutableListOf<String>()
        var failReplace = false
        var failSync = false
        override fun writeAndSync(staging: File, documents: PrivateDocuments) {
            events += "writeAndSync"
            delegate.writeAndSync(staging, documents)
        }
        override fun replace(staging: File, destination: File) {
            events += "replace"
            if (failReplace) throw IOException("synthetic rename failure")
            delegate.replace(staging, destination)
        }
        override fun syncDirectory(directory: File) {
            events += "syncDirectory"
            assertEquals(folder.canonicalFile, directory.canonicalFile)
            assertTrue(file.exists())
            if (failSync) throw IOException("synthetic directory sync failure")
            // Host JVM cannot certify Android fsync; the opt-in device test uses the real adapter.
        }
    }
}
