package com.example.monthlyexpense.analysis.architecture

import com.example.monthlyexpense.analysis.AnalysisUiState
import com.example.monthlyexpense.analysis.assembly.AnalysisComponent
import com.example.monthlyexpense.analysis.domain.AnalysisSnapshot
import com.example.monthlyexpense.analysis.security.ApiKeyVault
import com.example.monthlyexpense.analysis.settings.api.SettingsLoader
import com.example.monthlyexpense.analysis.session.api.AnalysisSessionCommands
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test

class AnalysisFeatureBoundaryTest {
    private val root="com/example/monthlyexpense/analysis/"
    @Test fun uiAndFeatureCannotReadSnapshotsVaultsOrApplicationServices() {
        listOf(FullVaultFixture::class.java to "ui/IllegalVault",PromptSnapshotFixture::class.java to "ui/IllegalSnapshot",
            ContainerFixture::class.java to "ui/IllegalContainer",UiContainerLookupFixture::class.java to "ui/IllegalLookup",
            ContainerFixture::class.java to "AnalysisViewModel",FullVaultFixture::class.java to "AnalysisSettingsViewModel",
            SnapshotPortFixture::class.java to "AnalysisViewModel",ModelFactoryFixture::class.java to "AnalysisViewModel",
            UiCommandsFixture::class.java to "ui/IllegalCommands",AssemblyFieldFixture::class.java to "AnalysisSettingsViewModel",
            UiCommandsFixture::class.java to "AnalysisSettingsViewModel",SettingsCommandsFixture::class.java to "AnalysisViewModel",
            RepositoryFixture::class.java to "runtime/IllegalRepository",RepositoryFixture::class.java to "tools/IllegalRepository",
            BackupFixture::class.java to "provider/IllegalBackup",AssemblyLoadsFixture::class.java to "assembly/IllegalLoad",
            AssemblyLaunchFixture::class.java to "assembly/IllegalLaunch",UiSnapshotGenericFixture::class.java to "ui/IllegalGeneric")
            .forEach { (fixture,owner) -> assertTrue("Missed $owner",violations(fixture,owner).isNotEmpty()) }
        assertEquals(emptyList<String>(),violations(UiProjectionFixture::class.java,"ui/LegalProjection"))
    }
    @Test fun publicSignaturesRejectImplementationReturnsGenericTypesParentsAndThrows() {
        listOf(ApiReturnsVaultFixture::class.java,UiSnapshotGenericFixture::class.java,ApiAndroidParentFixture::class.java,
            ApiThrowsAndroidFixture::class.java).forEach { fixture ->
            assertTrue("Missed signature of ${fixture.simpleName}",violations(fixture,"session/api/IllegalSignature").isNotEmpty())
        }
        assertTrue(violations(ModelFactoryFixture::class.java,"runtime/IllegalFactory").isNotEmpty())
        assertTrue(violations(ProviderBindingFixture::class.java,"provider/IllegalBinding").isNotEmpty())
        assertEquals(emptyList<String>(),violations(UiCommandsFixture::class.java,"AnalysisViewModel"))
    }
    private fun violations(type:Class<*>,owner:String)=AnalysisDependencyRules.violations(AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type),root+owner))
    @Test fun assemblyOnlyExposesTheThreeAndroidFactoryViews() {
        val public=AnalysisComponent::class.java.declaredMethods.filter { java.lang.reflect.Modifier.isPublic(it.modifiers) && !it.isSynthetic }
        assertEquals(setOf("getAnalysisFactory","getSettingsFactory","getActivityFactory"),public.map { it.name }.toSet())
        assertTrue(public.all { it.returnType==androidx.lifecycle.ViewModelProvider.Factory::class.java })
    }
}
internal class UiContainerLookupFixture {
    fun lookup(app:com.example.monthlyexpense.MonthlyExpenseApplication)=app.container.analysis
}
internal class UiCommandsFixture(val commands:AnalysisSessionCommands)
internal class SettingsCommandsFixture(val commands:com.example.monthlyexpense.analysis.settings.api.SettingsCommands)
internal class AssemblyFieldFixture(val component:AnalysisComponent)
internal class UiProjectionFixture(val projection:AnalysisUiState)
internal class UiSnapshotGenericFixture(val snapshots:List<List<AnalysisSnapshot>>)
internal class ApiReturnsVaultFixture { fun leak(vault:ApiKeyVault):ApiKeyVault=vault }
internal class ApiAndroidParentFixture:android.os.CancellationSignal.OnCancelListener { override fun onCancel() {} }
internal class ApiThrowsAndroidFixture { @Throws(android.os.RemoteException::class) fun call() {} }
internal class AssemblyLoadsFixture { suspend fun load(loader:SettingsLoader) { loader.initialize() } }
internal class AssemblyLaunchFixture { fun start(scope:CoroutineScope) { scope.launch {} } }
internal class RepositoryFixture(val repository:com.example.monthlyexpense.data.ExpenseRepositoryContract)
internal class BackupFixture(val backup:com.example.monthlyexpense.backup.ExpenseBackupManager)
