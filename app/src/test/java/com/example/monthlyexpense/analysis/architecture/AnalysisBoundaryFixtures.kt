package com.example.monthlyexpense.analysis.architecture

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.example.monthlyexpense.ExpenseDatabaseHelper
import com.example.monthlyexpense.analysis.data.AnalysisSnapshotReader
import com.example.monthlyexpense.analysis.data.api.SnapshotReader
import com.example.monthlyexpense.analysis.domain.AnalysisSnapshot
import java.net.Socket

// Real compiled fixtures, scanned as if they lived inside the protected module.
internal class AndroidFieldFixture(val context: Context)
internal class GenericAndroidFixture(val nested: List<List<Context>>)
internal class NetworkBodyFixture { fun open() = Socket("localhost", 1) }
internal class ApiImplementationFixture(val implementation: AnalysisSnapshotReader)
internal class LegalApiFixture(val snapshot: AnalysisSnapshot, val reader: SnapshotReader)
internal class WriteThroughHelperFixture { fun write(helper: ExpenseDatabaseHelper) = helper.budgetDao.setMonthlyBudget(java.time.YearMonth.of(2026, 10), 1) }
internal class RawWriteFixture { fun write(db: SQLiteDatabase) = db.execSQL("DELETE FROM expenses") }
internal class ReadThroughHelperFixture { fun read(helper: ExpenseDatabaseHelper) = helper.withAnalysisReadOnlyDatabase { it.version } }
internal class ReflectionFixture { fun resolve() = Class.forName("com.example.monthlyexpense.ExpenseDatabaseHelper") }
internal class ProcessFixture { fun execute() { Runtime.getRuntime().exec("unused-fixture-command") } }
internal class MethodHandleFixture { fun lookup() = java.lang.invoke.MethodHandles.lookup() }
internal class DirectHandleFixture { fun invoke(handle: java.lang.invoke.MethodHandle) = handle.invokeWithArguments() }
internal class ServiceLoaderFixture { fun <T> load(type: Class<T>) = java.util.ServiceLoader.load(type) }
internal annotation class TypeMarker(val value: kotlin.reflect.KClass<*>)
internal annotation class NestedMarker(val values: Array<TypeMarker>)
internal annotation class DefaultMarker(val value: kotlin.reflect.KClass<*> = Context::class)
@TypeMarker(Context::class)
internal class AnnotatedClassFixture
internal class AnnotatedFieldFixture { @field:TypeMarker(Context::class) val value = 1 }
internal class AnnotatedMethodFixture { @TypeMarker(Context::class) fun value() = 1 }
internal class AnnotatedParameterFixture { fun value(@TypeMarker(Context::class) value: Int) = value }
@NestedMarker([TypeMarker(Context::class)])
internal class AnnotatedNestedFixture
internal class EngineJsonFixture { fun json() = org.json.JSONObject() }
internal class ToolsDatabaseFixture(val helper: ExpenseDatabaseHelper)
internal class ToolsProviderFixture(val provider: com.example.monthlyexpense.analysis.provider.ProviderFixture)
internal class ToolsEngineFixture(val engine: com.example.monthlyexpense.analysis.engine.ExpenseAnalysisEngine)
internal class LegalToolsQueryFixture(val queries: com.example.monthlyexpense.analysis.engine.api.ExpenseAnalysisQueries)
internal class ProviderBindingFixture(val factory: com.example.monthlyexpense.analysis.tools.api.ToolSessionFactory)
internal class LegalProviderProtocolFixture(val definition: com.example.monthlyexpense.analysis.tools.api.ToolDefinition)
internal class EngineApiImplementationFixture(val engine: com.example.monthlyexpense.analysis.engine.ExpenseAnalysisEngine)
internal class PromptSnapshotFixture(val snapshot: AnalysisSnapshot)
internal class FullVaultFixture(val vault: com.example.monthlyexpense.analysis.security.ApiKeyVault)
internal class CredentialReaderFixture(val reader: com.example.monthlyexpense.analysis.security.api.CredentialReader)
internal class CredentialWriterFixture(val writer: com.example.monthlyexpense.analysis.security.api.CredentialWriter)
internal class CredentialMetadataFixture(val metadata: com.example.monthlyexpense.analysis.security.api.CredentialMetadata)
internal class ConcretePromptFixture(val prompt: com.example.monthlyexpense.analysis.prompt.AnalysisPromptBuilder)
internal class LegalPromptFixture(val context: com.example.monthlyexpense.analysis.domain.SessionPromptContext)
internal class LegalSettingsPromptFixture(val prompt: com.example.monthlyexpense.analysis.prompt.api.PromptComposer)
internal class StorageConcreteFixture(val storage: com.example.monthlyexpense.analysis.storage.AtomicAnalysisStorage)
internal class ProviderConcreteFixture(val provider: com.example.monthlyexpense.analysis.provider.DefaultCloudModelFactory)
internal class ProviderHttpFixture(val client: okhttp3.OkHttpClient)
internal class ProviderProfileFixture(val profile: com.example.monthlyexpense.analysis.settings.api.ModelProfile)
internal class ProviderSessionFixture(val session: com.example.monthlyexpense.analysis.provider.api.CloudModelSession)
internal class ProviderToolHandlerFixture(val session: com.example.monthlyexpense.analysis.tools.api.ToolSession)
internal class RuntimeConcreteFixture(val runtime: com.example.monthlyexpense.analysis.runtime.AnalysisAgentRuntime)
internal class RuntimePortFixture(val runner: com.example.monthlyexpense.analysis.runtime.api.AgentRunner)
internal class ModelFactoryFixture(val factory: com.example.monthlyexpense.analysis.provider.api.CloudModelFactory)
internal class SnapshotPortFixture(val reader: SnapshotReader)
internal class GuardPortFixture(val guard: com.example.monthlyexpense.analysis.data.api.SessionGuard)
internal class ContainerFixture(val container: com.example.monthlyexpense.AppContainer)
internal class SuspendedAndroidFixture {
    suspend fun read() { kotlinx.coroutines.yield(); android.os.SystemClock.elapsedRealtime() }
}
