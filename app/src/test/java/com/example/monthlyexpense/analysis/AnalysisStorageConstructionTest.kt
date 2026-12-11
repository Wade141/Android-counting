package com.example.monthlyexpense.analysis

import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.example.monthlyexpense.analysis.storage.AtomicAnalysisStorage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class AnalysisStorageConstructionTest {
    @Test fun constructionDoesNotResolveOrCreateThePrivateDirectory() = runTest {
        var paths=0
        val context=object:ContextWrapper(ApplicationProvider.getApplicationContext()) {
            override fun getNoBackupFilesDir():File { paths++; return super.getNoBackupFilesDir() }
        }
        val storage=AtomicAnalysisStorage(context)
        assertEquals(0,paths)
        assertNull(storage.readSettings())
        assertEquals(1,paths)
        storage.readCredentials()
        assertEquals(1,paths)
    }
}
