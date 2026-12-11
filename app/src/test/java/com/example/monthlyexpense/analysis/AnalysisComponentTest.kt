package com.example.monthlyexpense.analysis

import android.content.ContextWrapper
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.monthlyexpense.ExpenseDatabaseHelper
import com.example.monthlyexpense.analysis.assembly.AnalysisComponent
import com.example.monthlyexpense.analysis.session.api.AnalysisSessionStatus
import com.example.monthlyexpense.budget.BudgetSettings
import com.example.monthlyexpense.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class) @Config(sdk=[35],application=android.app.Application::class)
class AnalysisComponentTest {
    @Test fun realAssemblyIsLazyAndUsesTheInjectedHostRestoreCoordinator() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        var privatePaths=0
        val context=object:ContextWrapper(ApplicationProvider.getApplicationContext()) {
            override fun getNoBackupFilesDir():File { privatePaths++; return super.getNoBackupFilesDir() }
        }
        val helper=ExpenseDatabaseHelper(context); val budget=BudgetSettings(context)
        val coordinator=ForegroundPersistenceCoordinator(ForegroundSettingsBaseline(false,false,false))
        val component=AnalysisComponent(context,helper,coordinator,budget,DataChangePublisher(),StandardTestDispatcher(testScheduler))
        assertEquals(0,privatePaths)
        val chatFactory=component.analysisFactory; component.settingsFactory; component.activityFactory
        runCurrent(); assertEquals(0,privatePaths)
        val vm=chatFactory.create(AnalysisViewModel::class.java)
        val store=ViewModelStore().apply { put("chat",vm) }
        try {
            runCurrent(); assertEquals(0,privatePaths)
            coordinator.beginRestore(); runCurrent()
            assertEquals(AnalysisSessionStatus.DataChanged,vm.state.value.session.status)
        } finally { store.clear(); helper.close(); Dispatchers.resetMain() }
    }
}
