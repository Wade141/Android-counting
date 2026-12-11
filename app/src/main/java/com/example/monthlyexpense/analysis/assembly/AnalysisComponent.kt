package com.example.monthlyexpense.analysis.assembly

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.monthlyexpense.ExpenseDatabaseHelper
import com.example.monthlyexpense.budget.BudgetSettings
import com.example.monthlyexpense.data.*
import com.example.monthlyexpense.analysis.*
import com.example.monthlyexpense.analysis.data.*
import com.example.monthlyexpense.analysis.engine.DefaultAnalysisQueryFactory
import com.example.monthlyexpense.analysis.tools.DefaultToolSessionFactory
import com.example.monthlyexpense.analysis.settings.*
import com.example.monthlyexpense.analysis.security.*
import com.example.monthlyexpense.analysis.security.api.CredentialReader
import com.example.monthlyexpense.analysis.storage.AtomicAnalysisStorage
import com.example.monthlyexpense.analysis.prompt.AnalysisPromptBuilder
import com.example.monthlyexpense.analysis.provider.*
import com.example.monthlyexpense.analysis.provider.spi.*
import com.example.monthlyexpense.analysis.runtime.*
import com.example.monthlyexpense.analysis.session.*
import kotlinx.coroutines.CoroutineDispatcher

/** Application-scoped wiring. No loads, subscriptions, database opens, probes, or jobs here. */
internal class AnalysisComponent(context:Context,helper:ExpenseDatabaseHelper,coordinator:ForegroundPersistenceCoordinator,
    budget:BudgetSettings,changes:DataChangePublisher,io:CoroutineDispatcher) {
    private val clock=DeviceClock()
    private val presets:ProviderPresetCatalog=StaticProviderPresetCatalog()
    private val storage=AtomicAnalysisStorage(context)
    private val vault=ApiKeyVault(storage,AndroidCipherKeyProvider())
    private val prompts=AnalysisPromptBuilder()
    private val settings=AnalysisSettingsController(AnalysisSettingsStore(storage),vault,vault,prompts,storage)
    private val snapshots=AnalysisSnapshotReader(helper,coordinator,budget,io,clock)
    private val guard=LedgerSessionGuard(helper,coordinator,changes,io)
    private val wirePolicy=DefaultProtocolWirePolicy()
    private val modelFactory=DefaultCloudModelFactory(ModelHttpTransport(vault,wirePolicy))
    private val toolFactory=DefaultToolSessionFactory(DefaultAnalysisQueryFactory())
    private val preparer=DefaultSessionPreparer(snapshots,modelFactory,toolFactory,prompts,clock)
    private val runner=AnalysisAgentRuntime(RunLimits(),clock)
    private val probe=ProviderProbe(vault,object:ModelTransportFactory {
        override fun create(credentials:CredentialReader):ModelTransport=ModelHttpTransport(credentials,wirePolicy)
    },wirePolicy)
    val analysisFactory:ViewModelProvider.Factory=object:ViewModelProvider.Factory {
        override fun <T:ViewModel> create(modelClass:Class<T>):T {
            require(modelClass==AnalysisViewModel::class.java)
            val session=AnalysisSessionController(preparer,guard,settings,runner)
            return modelClass.cast(AnalysisViewModel(session,session,session,settings,io,clock))!!
        }
    }
    val settingsFactory:ViewModelProvider.Factory=object:ViewModelProvider.Factory {
        override fun <T:ViewModel> create(modelClass:Class<T>):T {
            require(modelClass==AnalysisSettingsViewModel::class.java)
            return modelClass.cast(AnalysisSettingsViewModel(settings,settings,settings,probe,io,presets))!!
        }
    }
    // Android's standard factory entry point, restricted to these two explicitly wired types.
    val activityFactory:ViewModelProvider.Factory=object:ViewModelProvider.Factory {
        override fun <T:ViewModel> create(modelClass:Class<T>):T=when(modelClass) {
            AnalysisViewModel::class.java -> analysisFactory.create(modelClass)
            AnalysisSettingsViewModel::class.java -> settingsFactory.create(modelClass)
            else -> throw IllegalArgumentException("UNSUPPORTED_ANALYSIS_VIEW_MODEL")
        }
    }
}
