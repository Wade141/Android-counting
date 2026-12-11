package com.example.monthlyexpense.analysis.architecture

/** UI and Android assembly are separate graph nodes, so entry -> UI -> feature stays acyclic. */
internal object AnalysisFeatureBoundaryRules {
    private const val HOST="com/example/monthlyexpense/"
    private const val ROOT=HOST+"analysis/"
    private val projections=setOf("AnalysisUiState","GrantDraft","AnalysisSettingsUiState","ProfileDraft","ProviderPresetDefinition").map { ROOT+it }.toSet()
    private val catalogs=setOf("ProviderPresetCatalog","StaticProviderPresetCatalog").map { ROOT+it }.toSet()
    private val viewModels=setOf("AnalysisViewModel","AnalysisSettingsViewModel").map { ROOT+it }.toSet()
    private val entry=setOf("AnalysisActivity","AnalysisMenuKt","ComposableSingletons\$AnalysisActivityKt").map { ROOT+it }.toSet()
    private val evidence=setOf("AnalysisEvidence","EvidencePayload","EvidenceMetadata","ExpenseEvidenceRow","DateRange",
        "AnalysisCategory","AnalysisSource","ExpenseScope","AnalysisFilter","SummaryResult","SummaryGroup","GroupBy",
        "TrendResult","TrendPoint","TrendBucket","ComparisonResult","CategoryDifference","BudgetResult","BudgetOrigin","CurrentDayBudget")
        .map { ROOT+"domain/"+it }.toSet()
    private val wiring=setOf("data/DeviceClock","storage/AtomicAnalysisStorage","security/ApiKeyVault","security/AndroidCipherKeyProvider",
        "prompt/AnalysisPromptBuilder","settings/AnalysisSettingsController","settings/AnalysisSettingsStore","data/AnalysisSnapshotReader",
        "data/LedgerSessionGuard","provider/DefaultCloudModelFactory","provider/ModelHttpTransport","provider/ProviderProbe","provider/DefaultProtocolWirePolicy",
        "tools/DefaultToolSessionFactory","engine/DefaultAnalysisQueryFactory","session/DefaultSessionPreparer",
        "runtime/AnalysisAgentRuntime","runtime/RunLimits","session/AnalysisSessionController","session/SessionPreparer",
        "security/CipherKeyProvider","tools/AnalysisToolRegistry")
        .map { ROOT+it }.toSet()
    fun module(name:String):String?=when {
        name.substringBefore('$') in projections+viewModels+catalogs -> "feature"
        name.substringBefore('$') in entry || name.startsWith(ROOT+"ComposableSingletons\$AnalysisActivityKt") -> "entry"
        name.startsWith(ROOT+"ui/") -> "ui"
        name.startsWith(ROOT+"assembly/") -> "assembly"
        else -> null
    }
    fun allows(owner:String,dep:String):Boolean {
        val base=dep.substringBefore('$')
        val from=owner.substringBefore('$')
        val feature=base in projections || base in viewModels
        val settings=dep.startsWith(ROOT+"settings/api/")
        val session=dep.startsWith(ROOT+"session/api/")
        return when(module(owner)) {
            "feature" -> base in projections || base==from ||
                from in setOf(ROOT+"StaticProviderPresetCatalog",ROOT+"AnalysisSettingsViewModel") && base==ROOT+"ProviderPresetCatalog" ||
                settings && (from==ROOT+"AnalysisSettingsViewModel" || base !in setOf("SettingsCommands","SettingsLoader","SettingsReadPort").map { ROOT+"settings/api/"+it }) ||
                from==ROOT+"AnalysisViewModel" && dep==ROOT+"settings/api/SettingsReadPort" ||
                session && from in setOf(ROOT+"AnalysisViewModel",ROOT+"AnalysisUiState") &&
                    (from==ROOT+"AnalysisViewModel" || base !in setOf("AnalysisSessionCommands","AnalysisSessionStatePort","AnalysisSessionLifecycle").map { ROOT+"session/api/"+it }) ||
                from in setOf(ROOT+"GrantDraft",ROOT+"AnalysisViewModel") && base in setOf(ROOT+"domain/DataGrant",ROOT+"domain/DateRange") ||
                from==ROOT+"AnalysisSettingsViewModel" && base in setOf(ROOT+"provider/api/ModelProbe",ROOT+"provider/api/ProbeResult") ||
                from in setOf(ROOT+"AnalysisSettingsUiState",ROOT+"AnalysisSettingsViewModel") && dep==ROOT+"prompt/api/PromptDefaults" ||
                from in viewModels && dep in setOf("androidx/lifecycle/ViewModel","androidx/lifecycle/ViewModelKt")
            "ui" -> from == ROOT+"ui/AnalysisSettingsPanelKt" && dep in setOf(HOST+"R", HOST+"R\$drawable") ||
                dep.startsWith(ROOT+"ui/") || base in projections || settings &&
                base in setOf("ModelProfile","ApiProtocol","ApiAuthScheme","AnalysisSettings","SettingsState").map { ROOT+"settings/api/"+it } ||
                session && base !in setOf("AnalysisSessionCommands","AnalysisSessionStatePort","AnalysisSessionLifecycle").map { ROOT+"session/api/"+it } ||
                base in evidence || compose(dep)
            "entry" -> module(dep)=="entry" || dep.startsWith(ROOT+"ui/") || feature || dep==ROOT+"session/api/AnalysisSessionState" ||
                dep==ROOT+"assembly/AnalysisComponent" || dep in setOf(HOST+"MonthlyExpenseApplication",HOST+"AppContainer",
                    HOST+"ui/ExpenseAppScreenKt",HOST+"ui/menu/FeatureMenuItem",HOST+"ui/settings/CardAppearance",
                    "android/os/Bundle","android/content/Context","android/content/Intent","android/view/Window","android/view/WindowManager\$LayoutParams",
                    "android/app/Application","androidx/activity/ComponentActivity","androidx/activity/compose/ComponentActivityKt",
                    "androidx/activity/compose/BackHandlerKt","androidx/lifecycle/compose/FlowExtKt","androidx/lifecycle/ViewModel",
                    "androidx/lifecycle/ViewModelProvider","androidx/lifecycle/ViewModelProvider\$Factory","androidx/lifecycle/ViewModelStoreOwner",
                    "androidx/lifecycle/LifecycleOwner","androidx/lifecycle/Lifecycle","androidx/lifecycle/Lifecycle\$State",
                    "androidx/compose/ui/platform/AndroidCompositionLocals_androidKt","kotlin/reflect/KFunction") || compose(dep)
            "assembly" -> dep.startsWith(ROOT+"assembly/") || base in wiring || base in viewModels || base in catalogs ||
                dep.startsWith(ROOT) && dep.contains("/api/") || dep in setOf(ROOT+"provider/spi/ProtocolWirePolicy",ROOT+"provider/spi/ModelTransport",ROOT+"provider/spi/ModelTransportFactory",
                    ROOT+"security/spi/CredentialDocument",ROOT+"settings/spi/SettingsDocument",ROOT+"settings/spi/SettingsPersistence",
                    ROOT+"settings/spi/SettingsTransaction","kotlinx/coroutines/flow/Flow") ||
                base in setOf(HOST+"ExpenseDatabaseHelper",HOST+"budget/BudgetSettings",HOST+"data/ForegroundPersistenceCoordinator",HOST+"data/DataChangePublisher",
                    "android/content/Context","androidx/lifecycle/ViewModel","androidx/lifecycle/ViewModelProvider")
            else -> false
        }
    }
    fun callViolations(type:InspectedAnalysisClass):List<String> = type.calls.mapNotNull { call ->
        val module=module(type.owner)
        val method=call.method.substringBefore('-').substringBefore('$')
        val illegal=when {
            module=="assembly" && call.owner.startsWith(ROOT) && !call.owner.startsWith(ROOT+"assembly/") -> method!="<init>"
            module=="assembly" && call.owner.startsWith("kotlinx/coroutines/") -> true
            module in setOf("ui","entry","feature","assembly") && call.owner.startsWith("kotlin/reflect/") -> true
            call.owner==HOST+"AppContainer" -> module!="entry" || method!="getAnalysis"
            call.owner==HOST+"MonthlyExpenseApplication" -> module!="entry" || method!="getContainer"
            else -> false
        }
        if(illegal) "${type.owner} -> forbidden composition/host access ${call.owner}.${call.method}" else null
    }
    private fun compose(dep:String)=dep=="kotlin/reflect/KProperty" ||
        dep.startsWith("androidx/compose/") && !dep.startsWith("androidx/compose/ui/platform/Android")
}
