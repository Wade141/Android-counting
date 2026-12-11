package com.example.monthlyexpense.analysis

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.monthlyexpense.ExpenseDatabaseHelper
import com.example.monthlyexpense.analysis.settings.AnalysisSettingsStore
import com.example.monthlyexpense.analysis.settings.api.AnalysisSettings
import com.example.monthlyexpense.analysis.storage.*
import com.example.monthlyexpense.backup.ExpenseBackupManager
import com.example.monthlyexpense.budget.BudgetSettings
import com.example.monthlyexpense.notification.AutoBookkeepingSettings
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class) @Config(sdk=[35],application=android.app.Application::class)
class AnalysisBackupIsolationTest {
    @Test fun realLedgerExportsIgnorePrivateAiDocuments()=runTest {
        val context=ApplicationProvider.getApplicationContext<Context>()
        // Host file IO seam skips Android-only directory fsync, as in the T3 storage tests.
        val disk=AndroidAtomicFileOperations()
        val storage=AtomicAnalysisStorage(File(context.noBackupFilesDir,"analysis-private-v1.bin"),object:AtomicFileOperations by disk {
            override fun syncDirectory(directory:File) { check(directory.isDirectory) }
        })
        AnalysisSettingsStore(storage).save(AnalysisSettings(listOf(modelProfile().copy(displayName="private-profile-marker")),
            "profile","private-prompt-marker",true))
        storage.updateCredentials { "synthetic-encrypted-document-marker".toByteArray() }
        ExpenseDatabaseHelper(context).use { helper ->
            val backup=ExpenseBackupManager(helper.backupDao,BudgetSettings(context),AutoBookkeepingSettings(context))
            val json=backup.exportJson(); val csv=backup.exportCsv()
            listOf("private-profile-marker","private-prompt-marker","synthetic-encrypted-document-marker","apiKey","userPrompt").forEach {
                assertFalse(json.contains(it)); assertFalse(csv.contains(it))
            }
            assertEquals(9,helper.readableDatabase.version)
        }
        assertTrue(File(context.noBackupFilesDir,"analysis-private-v1.bin").isFile)
    }
}
