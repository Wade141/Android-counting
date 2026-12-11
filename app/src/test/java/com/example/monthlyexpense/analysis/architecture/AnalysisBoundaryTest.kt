package com.example.monthlyexpense.analysis.architecture

import com.example.monthlyexpense.ExpenseDatabaseHelper
import org.junit.Assert.*
import org.junit.Test

class AnalysisBoundaryTest {
    private val root = "com/example/monthlyexpense/analysis/"

    @Test fun production_respectsDeclaredBoundaries() {
        val classes = AnalysisClassScanner.classesAt(ExpenseDatabaseHelper::class.java)
            .filterKeys { it.startsWith(root) }
        assertTrue("No analysis production classes scanned", classes.isNotEmpty())
        for (required in listOf("domain/AnalysisSnapshot", "data/api/SnapshotReader", "data/api/SessionGuard", "data/AnalysisSnapshotReader", "data/AnalysisSnapshotQuery", "data/LedgerSessionGuard",
            "engine/ExpenseAnalysisEngine", "engine/api/ExpenseAnalysisQueries", "tools/BoundToolSession", "tools/api/ToolSession",
            "settings/AnalysisSettingsController", "settings/AnalysisSettingsStore", "security/ApiKeyVault",
            "security/AndroidCipherKeyProvider", "prompt/AnalysisPromptBuilder", "storage/AtomicAnalysisStorage",
            "provider/ModelHttpTransport", "provider/ProviderProbe", "provider/ProtocolSession", "provider/DefaultCloudModelFactory",
            "provider/ChatCompletionsSession", "provider/OpenAiResponsesSession", "provider/AnthropicMessagesSession",
            "provider/AnthropicMessagesCodec", "provider/api/CloudModelSession",
            "runtime/AnalysisAgentRuntime", "runtime/RunBudget", "runtime/api/AgentRunner",
            "session/AnalysisSessionController", "session/DefaultSessionPreparer", "session/SessionPreparer",
            "session/SessionAdmission", "session/GuardedModelSession", "session/GuardedToolSession",
            "session/api/AnalysisSessionCommands", "session/api/AnalysisSessionStatePort", "session/api/AnalysisSessionLifecycle",
            "AnalysisActivity", "AnalysisViewModel", "AnalysisSettingsViewModel", "AnalysisUiState", "AnalysisSettingsUiState",
            "ProviderPresetCatalog", "ProviderPresetDefinition", "StaticProviderPresetCatalog",
            "assembly/AnalysisComponent", "ui/AnalysisScreenKt", "ui/AnalysisSettingsPanelKt", "ui/AnalysisEvidenceCardKt")) {
            assertTrue("Missing from scan: $required", classes.containsKey(root + required))
        }
        val inspected = classes.values.map { AnalysisClassScanner.scan(it) }
        val failures = inspected.flatMap { AnalysisDependencyRules.violations(it) }
        assertEquals(failures.joinToString("\n"), emptyList<String>(), failures)
        assertTrue(AnalysisDependencyRules.cycles(inspected).isEmpty())
        println("Analysis architecture: scanned ${classes.size} production classes including generated coroutine classes")
    }

    @Test fun compiledNegativeFixtures_areRejected() {
        val cases = listOf(
            AndroidFieldFixture::class.java to "domain/IllegalAndroid",
            GenericAndroidFixture::class.java to "domain/IllegalGeneric",
            NetworkBodyFixture::class.java to "domain/IllegalNetwork",
            ApiImplementationFixture::class.java to "data/api/IllegalImplementation",
            WriteThroughHelperFixture::class.java to "data/IllegalWrite",
            RawWriteFixture::class.java to "data/IllegalRawWrite",
            ReflectionFixture::class.java to "data/IllegalReflection",
            ProcessFixture::class.java to "domain/IllegalProcess",
            MethodHandleFixture::class.java to "domain/IllegalDynamicLookup",
            DirectHandleFixture::class.java to "domain/IllegalDirectHandle",
            ServiceLoaderFixture::class.java to "domain/IllegalServiceLoader"
        )
        cases.forEach { (type, owner) ->
            val result = AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type), root + owner)
            assertTrue("Missed ${type.simpleName}", AnalysisDependencyRules.violations(result).isNotEmpty())
        }
    }

    @Test fun t2CompiledBoundaries_rejectImplementationAndPlatformLeaks() {
        val cases = listOf(AndroidFieldFixture::class.java to "engine/IllegalAndroid", EngineJsonFixture::class.java to "engine/IllegalJson",
            NetworkBodyFixture::class.java to "engine/IllegalNetwork", ToolsDatabaseFixture::class.java to "tools/IllegalDatabase",
            ToolsProviderFixture::class.java to "tools/IllegalProvider",
            ToolsEngineFixture::class.java to "tools/IllegalEngine", ProviderBindingFixture::class.java to "provider/IllegalBinding",
            EngineApiImplementationFixture::class.java to "engine/api/IllegalImplementation")
        cases.forEach { (type, owner) -> assertTrue("Missed ${type.simpleName}", AnalysisDependencyRules.violations(
            AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type), root + owner)).isNotEmpty()) }
        listOf(LegalToolsQueryFixture::class.java to "tools/LegalQuery", LegalProviderProtocolFixture::class.java to "provider/LegalProtocol")
            .forEach { (type, owner) -> assertEquals(emptyList<String>(), AnalysisDependencyRules.violations(
                AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type), root + owner))) }
    }

    @Test fun evidenceTypes_doNotReferenceRawRecordsOrSnapshots() {
        val all = AnalysisClassScanner.classesAt(ExpenseDatabaseHelper::class.java).mapValues { AnalysisClassScanner.scan(it.value) }
        val classes = all.filterKeys {
            it.startsWith(root + "domain/Evidence") || it.startsWith(root + "domain/AnalysisEvidence") || it.startsWith(root + "domain/ExpenseEvidenceRow")
        }
        assertTrue(classes.isNotEmpty())
        val visited = mutableSetOf<String>()
        fun inspect(name: String) {
            if (!visited.add(name)) return
            assertFalse("Raw snapshot reachable from evidence", name == root + "domain/AnalysisSnapshot")
            assertFalse("Raw expense reachable from evidence", name == root + "domain/AnalysisExpense")
            all[name]?.dependencies?.filter { it.startsWith(root + "domain/") }?.forEach(::inspect)
        }
        classes.keys.forEach(::inspect)
    }

    @Test fun t3Capabilities_rejectFullVaultAndCrossModuleImplementations() {
        listOf(PromptSnapshotFixture::class.java to "prompt/IllegalSnapshot",
            FullVaultFixture::class.java to "prompt/IllegalVault",
            FullVaultFixture::class.java to "settings/IllegalVault",
            FullVaultFixture::class.java to "provider/IllegalVault",
            FullVaultFixture::class.java to "ui/IllegalVault",
            CredentialReaderFixture::class.java to "settings/IllegalReader",
            CredentialWriterFixture::class.java to "provider/IllegalWriter",
            CredentialMetadataFixture::class.java to "provider/IllegalMetadata",
            ConcretePromptFixture::class.java to "settings/IllegalPrompt",
            ConcretePromptFixture::class.java to "prompt/api/IllegalImplementation",
            ToolsProviderFixture::class.java to "settings/IllegalProbe",
            StorageConcreteFixture::class.java to "settings/IllegalStorage",
            AndroidFieldFixture::class.java to "settings/AnalysisSettingsController")
            .forEach { (type, owner) -> assertTrue("Missed $owner", AnalysisDependencyRules.violations(
                AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type), root + owner)).isNotEmpty()) }
        listOf(CredentialWriterFixture::class.java to "settings/LegalWriter",
            CredentialMetadataFixture::class.java to "settings/LegalMetadata",
            CredentialReaderFixture::class.java to "provider/LegalReader",
            LegalPromptFixture::class.java to "prompt/LegalContext",
            LegalSettingsPromptFixture::class.java to "settings/LegalPrompt")
            .forEach { (type, owner) -> assertEquals("Rejected $owner", emptyList<String>(), AnalysisDependencyRules.violations(
                AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type), root + owner))) }
    }

    @Test fun legalFixtures_pass() {
        listOf(LegalApiFixture::class.java to "data/api/Legal", ReadThroughHelperFixture::class.java to "data/LegalRead")
            .forEach { (type, owner) ->
                assertEquals(emptyList<String>(), AnalysisDependencyRules.violations(
                    AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type), root + owner)))
            }
    }

    @Test fun t4ProviderCapabilities_excludeLedgerHandlersUiAndWriters() {
        listOf(PromptSnapshotFixture::class.java to "provider/IllegalSnapshot",
            ApiImplementationFixture::class.java to "provider/IllegalReader",
            ToolsEngineFixture::class.java to "provider/IllegalEngine",
            ProviderBindingFixture::class.java to "provider/IllegalBinding",
            ProviderToolHandlerFixture::class.java to "provider/IllegalHandler",
            AndroidFieldFixture::class.java to "provider/IllegalUi",
            CredentialWriterFixture::class.java to "provider/IllegalWriter",
            ProviderConcreteFixture::class.java to "provider/api/IllegalImplementation",
            ProviderHttpFixture::class.java to "provider/api/IllegalHttp",
            ProviderHttpFixture::class.java to "provider/spi/IllegalHttp",
            CredentialReaderFixture::class.java to "provider/api/IllegalReader",
            ProviderConcreteFixture::class.java to "settings/IllegalProvider")
            .forEach { (type, owner) -> assertTrue("Missed $owner", AnalysisDependencyRules.violations(
                AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type), root + owner)).isNotEmpty()) }
        listOf(ProviderProfileFixture::class.java to "provider/api/CloudModelFactory",
            ProviderProfileFixture::class.java to "provider/spi/ModelTransport",
            ProviderSessionFixture::class.java to "provider/api/CloudModelFactory",
            LegalProviderProtocolFixture::class.java to "provider/api/CloudModelFactory",
            CredentialReaderFixture::class.java to "provider/spi/ModelTransportFactory")
            .forEach { (type, owner) -> assertEquals("Rejected $owner", emptyList<String>(), AnalysisDependencyRules.violations(
                AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type), root + owner))) }
    }

    @Test fun scannerIncludesClassLiteralsInsideAnnotations() {
        listOf(AnnotatedClassFixture::class.java, AnnotatedFieldFixture::class.java, AnnotatedMethodFixture::class.java,
            AnnotatedParameterFixture::class.java, AnnotatedNestedFixture::class.java, DefaultMarker::class.java).forEach { type ->
            val inspected = AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type), root + "domain/IllegalAnnotated")
            assertTrue("Annotation values were skipped in ${type.simpleName}", "android/content/Context" in inspected.dependencies)
        }
    }

    @Test fun t5RuntimeAndSessionCapabilitiesCannotBypassTheirPorts() {
        listOf(PromptSnapshotFixture::class.java to "runtime/IllegalSnapshot",
            ProviderProfileFixture::class.java to "runtime/IllegalProfile",
            AndroidFieldFixture::class.java to "runtime/IllegalAndroid",
            EngineJsonFixture::class.java to "runtime/IllegalJson",
            GuardPortFixture::class.java to "runtime/IllegalGuard",
            SnapshotPortFixture::class.java to "runtime/IllegalReader",
            CredentialReaderFixture::class.java to "runtime/IllegalKey",
            ProviderBindingFixture::class.java to "runtime/IllegalBinding",
            ModelFactoryFixture::class.java to "runtime/IllegalFactory",
            RuntimeConcreteFixture::class.java to "runtime/api/IllegalImplementation",
            ContainerFixture::class.java to "session/IllegalContainer",
            RuntimeConcreteFixture::class.java to "session/IllegalRuntime",
            ConcretePromptFixture::class.java to "session/IllegalPrompt",
            ProviderConcreteFixture::class.java to "session/IllegalProvider",
            CredentialReaderFixture::class.java to "session/IllegalKey",
            SnapshotPortFixture::class.java to "session/AnalysisSessionController",
            ModelFactoryFixture::class.java to "session/AnalysisSessionController",
            ProviderBindingFixture::class.java to "session/AnalysisSessionController",
            LegalSettingsPromptFixture::class.java to "session/AnalysisSessionController",
            RuntimeConcreteFixture::class.java to "session/api/IllegalRuntime")
            .forEach { (type, owner) -> assertTrue("Missed $owner", AnalysisDependencyRules.violations(
                AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type), root + owner)).isNotEmpty()) }
        listOf(ProviderSessionFixture::class.java to "runtime/LegalModel",
            ProviderToolHandlerFixture::class.java to "runtime/LegalTool",
            RuntimePortFixture::class.java to "session/LegalRunner",
            SnapshotPortFixture::class.java to "session/DefaultSessionPreparer",
            ModelFactoryFixture::class.java to "session/DefaultSessionPreparer",
            ProviderBindingFixture::class.java to "session/DefaultSessionPreparer",
            LegalSettingsPromptFixture::class.java to "session/DefaultSessionPreparer")
            .forEach { (type, owner) -> assertEquals("Rejected $owner", emptyList<String>(), AnalysisDependencyRules.violations(
                AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type), root + owner))) }
    }

    @Test fun scannerIncludesGeneratedCoroutineBodies() {
        val name = SuspendedAndroidFixture::class.java.name.replace('.', '/')
        val classes = AnalysisClassScanner.classesAt(SuspendedAndroidFixture::class.java)
            .filterKeys { it == name || it.startsWith("$name$") }
        assertTrue("Coroutine fixture not compiled", classes.size > 1)
        val violations = classes.values.flatMap {
            AnalysisDependencyRules.violations(AnalysisClassScanner.scan(it, root + "domain/IllegalCoroutine"))
        }
        assertTrue(violations.any { it.contains("android/os/SystemClock") })
    }

    @Test fun emptyScanAndDependencyCycles_areRejected() {
        assertThrows(IllegalArgumentException::class.java) { AnalysisDependencyRules.cycles(emptyList()) }
        val first = AnalysisClassScanner.scan(AnalysisClassScanner.bytes(ApiImplementationFixture::class.java), root + "domain/Cycle")
        val second = AnalysisClassScanner.scan(AnalysisClassScanner.bytes(LegalApiFixture::class.java), root + "data/AnalysisSnapshotReader")
        assertFalse(AnalysisDependencyRules.cycles(listOf(first, second)).isEmpty())
    }
}
