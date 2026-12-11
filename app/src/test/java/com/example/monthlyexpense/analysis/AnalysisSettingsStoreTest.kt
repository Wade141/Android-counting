package com.example.monthlyexpense.analysis

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.monthlyexpense.analysis.storage.*
import com.example.monthlyexpense.analysis.settings.*
import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.security.*
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runCurrent
import com.example.monthlyexpense.analysis.prompt.AnalysisPromptBuilder
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
// Storage tests need an Android Context, not the host application's WorkManager/database jobs.
@Config(sdk = [35], application = android.app.Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisSettingsStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = File(context.noBackupFilesDir, "analysis-test-${UUID.randomUUID()}")
    private val storage = hostStorage(file)
    private val settings = AnalysisSettingsStore(storage)
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val vault = ApiKeyVault(storage, CipherKeyProvider { key })
    private val profile = ModelProfile("p", "Demo", ApiProtocol.RESPONSES, "https://example.com/v1", "model", 1)
    private val config = AnalysisSettings(listOf(profile), "p", "偏好", true)
    @Test fun privateDocumentRoundTrips_withoutPlaintextKeyOrHostDatabase() = runTest {
        assertFalse(file.exists())
        storage.commit {
            settings.save(config)
            vault.put("p", "https://example.com", "not-on-disk-secret")
        }
        assertEquals(config, AnalysisSettingsStore(hostStorage(file)).load())
        assertFalse(file.readBytes().toString(Charsets.UTF_8).contains("not-on-disk-secret"))
        assertEquals("not-on-disk-secret", ApiKeyVault(hostStorage(file), CipherKeyProvider { key }).read("p", "https://example.com"))
        assertEquals(context.noBackupFilesDir.canonicalFile, requireNotNull(file.parentFile).canonicalFile)
    }
    @Test fun failedTransactionRollsBackBothDocuments_evenAfterStagedWrites() = runTest {
        storage.commit { settings.save(config); vault.put("p", "https://example.com", "old") }
        try {
            storage.commit {
                settings.save(config.copy(userPrompt = "new"))
                vault.put("p", "https://example.com", "new")
                throw IllegalStateException("synthetic failure")
            }
            fail()
        } catch (_: IllegalStateException) { }
        assertEquals(config, settings.load())
        assertEquals("old", vault.read("p", "https://example.com"))
        assertEquals(config, AnalysisSettingsStore(hostStorage(file)).load())
    }
    @Test fun cancellationRollsBack_andCorruptionIsNotDefaultSettings() = runTest {
        storage.commit { settings.save(config) }
        try {
            storage.commit { settings.save(config.copy(enabled = false)); throw kotlinx.coroutines.CancellationException() }
            fail()
        } catch (_: kotlinx.coroutines.CancellationException) { }
        assertEquals(config, settings.load())
        file.writeBytes(byteArrayOf(1, 2, 3))
        try { AnalysisSettingsStore(hostStorage(file)).load(); fail() } catch (e: SettingsReadException) { assertNull(e.cause) }
    }
    @Test fun freshStoreIsDisabled_andBrokenPathFailsSave() = runTest {
        assertFalse(settings.load().enabled)
        val blocker = File(context.noBackupFilesDir, "block-${UUID.randomUUID()}").apply { writeText("x") }
        val invalid = AnalysisSettingsStore(hostStorage(File(blocker, "child")))
        try { invalid.save(config); fail() } catch (_: SettingsReadException) { }
    }
    @Test fun concurrentCredentialReadAndSettingsWrite_doNotDeadlock() = runTest {
        vault.put("p", "https://example.com", "old")
        withTimeout(1000) {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val writing = async {
                storage.commit {
                    entered.complete(Unit); release.await()
                    vault.put("p", "https://example.com", "new")
                }
            }
            entered.await()
            val reading = async { vault.read("p", "https://example.com") }
            runCurrent()
            release.complete(Unit)
            writing.await()
            assertEquals("new", reading.await())
        }
    }
    @Test fun controllerEncryptionFailureRollsBackConfig_andKeyTogether() = runTest {
        val controller = AnalysisSettingsController(settings, vault, vault, AnalysisPromptBuilder(), storage)
        assertEquals(SettingsSaveResult.Saved, controller.saveProfile(profile, "old"))
        val failingVault = ApiKeyVault(storage, CipherKeyProvider { throw IllegalStateException("synthetic") })
        val broken = AnalysisSettingsController(settings, failingVault, failingVault, AnalysisPromptBuilder(), storage)
        broken.initialize()
        val previous = broken.state.value
        assertEquals(SettingsSaveResult.StorageFailed, broken.saveProfile(profile.copy(modelId = "new-model"), "new"))
        assertEquals(previous, broken.state.value)
        assertEquals("model", settings.load().profiles.single().modelId)
        assertEquals("old", vault.read("p", "https://example.com"))
    }
    @Test fun clearAllRecoversCorruptStorage_withoutReadingOrDecryptingOldKey() = runTest {
        file.writeBytes(byteArrayOf(1, 2, 3))
        val controller = AnalysisSettingsController(settings, vault, vault, AnalysisPromptBuilder(), storage)
        controller.initialize()
        assertTrue(controller.state.value is SettingsState.Failed)
        assertEquals(SettingsSaveResult.Saved, controller.clearAll())
        assertTrue(settings.load().profiles.isEmpty())
        assertTrue(vault.savedProfileIds().isEmpty())
        assertFalse(settings.load().enabled)
    }
    private fun hostStorage(file: File): AtomicAnalysisStorage {
        val disk = AndroidAtomicFileOperations()
        return AtomicAnalysisStorage(file, object : AtomicFileOperations by disk {
            // Windows/Robolectric cannot open and fsync Android directory descriptors.
            // Only this OS operation is replaced; real file sync and atomic move still run.
            override fun syncDirectory(directory: File) { check(directory.isDirectory) }
        })
    }
}
