package com.example.monthlyexpense.analysis.architecture

/** Fail closed for unknown modules; later tasks must add their concrete consumer/API whitelist. */
internal object AnalysisDependencyRules {
    private const val HOST = "com/example/monthlyexpense/"
    private const val ROOT = HOST + "analysis/"
    private val hostReadTypes = setOf("ExpenseDatabaseHelper", "budget/BudgetSettings",
        "data/ForegroundPersistenceCoordinator", "data/ForegroundReadState", "data/ForegroundReadTicket",
        "data/CoordinatedMutation", "data/DataChangePublisher", "data/DataRevisions", "data/DataDomain")
        .map { HOST + it }.toSet()
    private val hostCalls = mapOf(
        HOST + "ExpenseDatabaseHelper" to setOf("withAnalysisReadOnlyDatabase"),
        HOST + "budget/BudgetSettings" to setOf("getDailyBudgetCents"),
        HOST + "data/ForegroundPersistenceCoordinator" to setOf("readTicket", "isReadCurrent", "runRead", "commitReadIfCurrent", "getReadState"),
        HOST + "data/DataChangePublisher" to setOf("getRevisions")
    )
    // Compose plugin annotates every stable class in the current single :app compilation.
    // This exact compiler marker conveys no UI capability; no Compose package is exempted.
    private const val COMPILER_STABILITY = "androidx/compose/runtime/internal/StabilityInferred"
    private val valueTypes = setOf(
        "Object", "String", "StringBuilder", "CharSequence", "Class", "Enum", "Number", "Boolean", "Byte", "Short",
        "Integer", "Long", "Float", "Double", "Character", "Void", "Iterable", "Comparable", "Math", "StrictMath",
        "Throwable", "Exception", "RuntimeException", "IllegalArgumentException", "IllegalStateException",
        "UnsupportedOperationException", "ArithmeticException", "NullPointerException", "NoSuchFieldError", "Deprecated"
    ).map { "java/lang/$it" }.toSet()
    private val collectionTypes = setOf(
        "Collection", "Collections", "List", "Map", "Set", "Iterator", "ListIterator", "ArrayList", "LinkedHashMap",
        "HashMap", "LinkedHashSet", "HashSet", "SortedMap", "TreeMap", "Arrays", "Comparator", "Objects", "UUID", "Locale", "NoSuchElementException"
    ).map { "java/util/$it" }.toSet()
    // JVM 17 emits these in concat/lambda bootstrap signatures. Direct invocation stays forbidden.
    private val bootstrapTypes = setOf("CallSite", "MethodHandle", "MethodType", "MethodHandles\$Lookup",
        "StringConcatFactory", "LambdaMetafactory").map { "java/lang/invoke/$it" }.toSet()
    private val bootstrapCalls = mapOf(
        "java/lang/invoke/StringConcatFactory" to setOf("makeConcat", "makeConcatWithConstants"),
        "java/lang/invoke/LambdaMetafactory" to setOf("metafactory", "altMetafactory")
    )

    fun violations(type: InspectedAnalysisClass): List<String> {
        val failures = mutableListOf<String>()
        val module = module(type.owner)
        type.dependencies.forEach { dep ->
            val allowed = dep == COMPILER_STABILITY || when (module) {
                "feature", "ui", "entry", "assembly" -> pureLibrary(dep) ||
                    (module in setOf("feature", "entry") && coroutineLibrary(dep)) ||
                    (module=="assembly" && dep=="kotlinx/coroutines/CoroutineDispatcher") ||
                    AnalysisFeatureBoundaryRules.allows(type.owner,dep)
                "domain" -> dep.startsWith(ROOT + "domain/") || pureLibrary(dep)
                "data-api" -> dep.startsWith(ROOT + "domain/") || dep.startsWith(ROOT + "data/api/") ||
                    pureLibrary(dep) || dep == "kotlinx/coroutines/flow/Flow"
                "data" -> dep.startsWith(ROOT + "domain/") || dep.startsWith(ROOT + "data/") ||
                    dep.substringBefore('$') in hostReadTypes || pureLibrary(dep) ||
                    dep.startsWith("kotlinx/coroutines/") || dep.startsWith("android/database/") ||
                    dep in setOf("android/os/CancellationSignal", "android/os/OperationCanceledException", "java/io/Closeable",
                        "kotlin/io/CloseableKt", "java/util/concurrent/CancellationException")
                "engine-api" -> dep.startsWith(ROOT + "engine/api/") || dep.startsWith(ROOT + "domain/") || pureLibrary(dep)
                "runtime-api", "runtime" -> pureLibrary(dep) ||
                    dep.startsWith(ROOT + "runtime/" + if(module=="runtime-api") "api/" else "") ||
                    (if(module=="runtime-api") dep=="kotlinx/coroutines/flow/Flow" else coroutineLibrary(dep)) ||
                    dep.substringBefore('$') in runtimePorts
                "session-api" -> pureLibrary(dep) || dep.startsWith(ROOT + "session/api/") ||
                    dep in setOf(ROOT + "domain/DataGrant", ROOT + "domain/DateRange", ROOT + "domain/AnalysisEvidence",
                        "kotlinx/coroutines/flow/StateFlow", "kotlinx/coroutines/CoroutineScope")
                "session" -> pureLibrary(dep) || coroutineLibrary(dep) || dep.startsWith(ROOT + "session/") ||
                    dep.startsWith(ROOT + "runtime/api/") || dep.substringBefore('$') in sessionPorts ||
                    type.owner.substringBefore('$') == ROOT + "session/AnalysisSessionController" && dep == ROOT + "domain/EvidencePayload" ||
                    type.owner.substringBefore('$') == ROOT + "session/DefaultSessionPreparer" && dep.substringBefore('$') in preparationPorts
                "engine" -> dep.startsWith(ROOT + "engine/") || dep.startsWith(ROOT + "domain/") || pureLibrary(dep)
                "tools-api" -> dep.startsWith(ROOT + "tools/api/") || pureLibrary(dep) ||
                    dep == ROOT + "domain/AnalysisEvidence" && type.owner == ROOT + "tools/api/ToolResult" ||
                    dep == ROOT + "domain/AnalysisSnapshot" && type.owner == ROOT + "tools/api/ToolSessionFactory"
                "tools" -> dep.startsWith(ROOT + "tools/") || dep.startsWith(ROOT + "domain/") || pureLibrary(dep) ||
                    dep in setOf(ROOT + "engine/api/AnalysisQueryFactory", ROOT + "engine/api/ExpenseAnalysisQueries",
                        "android/util/JsonReader", "android/util/JsonToken", "java/io/StringReader", "java/io/Reader", "java/io/Closeable",
                        "kotlin/io/CloseableKt", "java/nio/charset/Charset", "java/nio/charset/StandardCharsets",
                        "java/util/concurrent/CancellationException", "org/json/JSONObject", "org/json/JSONArray") ||
                    dep.startsWith("kotlinx/coroutines/") && dep != "kotlinx/coroutines/GlobalScope"
                "provider-api" -> pureLibrary(dep) || dep.startsWith(ROOT + "provider/api/") ||
                    dep == ROOT + "settings/api/ModelProfile" && type.owner.substringBefore('$') in
                        setOf(ROOT + "provider/api/CloudModelFactory", ROOT + "provider/api/ModelProbe") ||
                    dep == ROOT + "tools/api/ToolDefinition" && type.owner == ROOT + "provider/api/CloudModelFactory" ||
                    dep == ROOT + "tools/api/ToolCall" && type.owner == ROOT + "provider/api/ModelTurn"
                "provider-spi" -> pureLibrary(dep) || dep in setOf(ROOT + "settings/api/ApiProtocol", ROOT + "settings/api/ApiAuthScheme") && type.owner.substringBefore('$') in setOf(ROOT + "provider/spi/ProtocolWirePolicy", ROOT + "provider/spi/WirePolicy") || dep.startsWith(ROOT + "provider/spi/") ||
                    dep == ROOT + "settings/api/ModelProfile" && type.owner == ROOT + "provider/spi/ModelTransport" ||
                    dep == ROOT + "security/api/CredentialReader" && type.owner == ROOT + "provider/spi/ModelTransportFactory"
                "provider" -> pureLibrary(dep) || coroutineLibrary(dep) || dep.startsWith(ROOT + "provider/") ||
                    dep in setOf(ROOT + "tools/api/ToolDefinition", ROOT + "tools/api/ToolCall",
                        ROOT + "settings/api/ModelProfile", ROOT + "settings/api/ApiProtocol", ROOT + "settings/api/ApiAuthScheme",
                        ROOT + "security/api/CredentialReader", ROOT + "security/api/CredentialException",
                        ROOT + "security/api/CredentialKeyValidation", "org/json/JSONObject", "org/json/JSONArray",
                        "android/util/JsonReader", "android/util/JsonToken", "java/io/StringReader", "java/io/Reader",
                        "java/io/Closeable", "kotlin/io/CloseableKt", "java/nio/charset/Charset") ||
                    providerTransportLibrary(type.owner, dep)
                "settings-api" -> dep.startsWith(ROOT + "settings/api/") || pureLibrary(dep) ||
                    dep == "kotlinx/coroutines/flow/StateFlow"
                "settings-spi" -> dep.startsWith(ROOT + "settings/spi/") || dep.startsWith(ROOT + "settings/api/") || pureLibrary(dep)
                "security-api" -> dep.startsWith(ROOT + "security/api/") || pureLibrary(dep)
                "security-spi" -> dep.startsWith(ROOT + "security/spi/") || pureLibrary(dep)
                "prompt-api", "prompt" -> dep.startsWith(ROOT + "prompt/" + if (module == "prompt-api") "api/" else "") ||
                    pureLibrary(dep) || dep in setOf(ROOT + "domain/SessionPromptContext", ROOT + "domain/DateRange")
                "settings" -> dep.startsWith(ROOT + "settings/") || pureLibrary(dep) || coroutineLibrary(dep) ||
                    dep.substringBefore('$') in setOf(ROOT + "security/api/CredentialWriter", ROOT + "security/api/CredentialMetadata",
                        ROOT + "security/api/CredentialKeyValidation", ROOT + "prompt/api/PromptComposer",
                        ROOT + "prompt/api/PromptValidation", ROOT + "prompt/api/PromptDefaults") ||
                    type.owner.substringBefore('$') == ROOT + "settings/ProfileValidation" && dep == "java/net/URI" ||
                    type.owner.substringBefore('$') == ROOT + "settings/SettingsDocumentCodec" &&
                        dep in setOf("org/json/JSONObject", "org/json/JSONArray", "java/nio/charset/Charset")
                "security" -> dep.startsWith(ROOT + "security/") || pureLibrary(dep) || coroutineLibrary(dep) ||
                    dep.startsWith("javax/crypto/") ||
                    dep in setOf("java/net/URI", "java/nio/charset/Charset", "java/security/Key", "java/security/SecureRandom",
                        "java/security/KeyStore", "java/security/KeyStore$" + "LoadStoreParameter", "java/security/spec/AlgorithmParameterSpec",
                        "java/io/ByteArrayInputStream", "java/io/ByteArrayOutputStream", "java/io/DataInputStream", "java/io/DataOutputStream",
                        "java/io/InputStream", "java/io/OutputStream", "java/io/Closeable", "kotlin/io/CloseableKt") ||
                    type.owner.substringBefore('$') == ROOT + "security/AndroidCipherKeyProvider" &&
                        dep.substringBefore('$') in setOf("android/security/keystore/KeyGenParameterSpec", "android/security/keystore/KeyProperties")
                "storage" -> dep.startsWith(ROOT + "storage/") || pureLibrary(dep) || coroutineLibrary(dep) ||
                    dep in setOf(ROOT + "settings/spi/SettingsDocument", ROOT + "settings/spi/SettingsTransaction",
                        ROOT + "settings/spi/SettingsCommitUncertainException", ROOT + "security/spi/CredentialDocument") || dep.startsWith("java/io/") ||
                    dep in setOf("java/nio/file/Files", "java/nio/file/Path", "java/nio/file/CopyOption", "java/nio/file/StandardCopyOption",
                        "kotlin/io/CloseableKt") ||
                    type.owner.substringBefore('$') == ROOT + "storage/AtomicAnalysisStorage" && dep == "android/content/Context" ||
                    type.owner == ROOT + "storage/AndroidAtomicFileOperations" &&
                        dep in setOf("android/system/Os", "android/system/OsConstants")
                else -> false
            }
            if (!allowed) failures += "${type.owner} -> $dep"
            if (type.owner.substringBefore('$') in setOf(ROOT+"provider/AnthropicMessagesCodec",
                    ROOT+"provider/ChatCompletionsCodec",ROOT+"provider/ResponsesCodec") &&
                !(pureLibrary(dep) || dep==COMPILER_STABILITY || dep.substringBefore('$') in setOf(
                    type.owner.substringBefore('$'), ROOT+"provider/ProtocolCodec",ROOT+"provider/DecodedModelTurn",ROOT+"provider/ProviderJson",
                    ROOT+"provider/ResponsesReplay",ROOT+"provider/api/ModelFailure",ROOT+"provider/api/ModelErrorCode",
                    ROOT+"provider/api/ModelInput",ROOT+"provider/api/ModelTurn",ROOT+"provider/api/ModelFinish",ROOT+"provider/api/TokenUsage",
                    ROOT+"settings/api/ModelProfile",ROOT+"tools/api/ToolDefinition",ROOT+"tools/api/ToolCall") ||
                    dep in setOf("org/json/JSONObject","org/json/JSONArray","java/nio/charset/Charset")))
                failures += "${type.owner} -> protocol codec capability $dep"
            if (type.owner.substringBefore('$') in setOf(ROOT+"provider/DefaultProtocolWirePolicy",
                    ROOT+"provider/spi/ProtocolWirePolicy",ROOT+"provider/spi/WirePolicy") &&
                !(pureLibrary(dep) || dep==COMPILER_STABILITY || dep.substringBefore('$') in setOf(
                    ROOT+"provider/DefaultProtocolWirePolicy", ROOT+"provider/spi/ProtocolWirePolicy",ROOT+"provider/spi/WirePolicy",
                    ROOT+"provider/api/ModelFailure",ROOT+"provider/api/ModelErrorCode",
                    ROOT+"settings/api/ApiProtocol",ROOT+"settings/api/ApiAuthScheme")))
                failures += "${type.owner} -> wire policy capability $dep"
            if (type.owner.substringBefore('$') == ROOT + "settings/SettingsDocumentCodec" &&
                !(pureLibrary(dep) || dep == COMPILER_STABILITY || dep.startsWith(ROOT + "settings/api/") ||
                    dep.substringBefore('$') in setOf(ROOT + "settings/SettingsDocumentCodec", ROOT + "settings/ProfileValidation") ||
                    dep in setOf("org/json/JSONObject","org/json/JSONArray","java/nio/charset/Charset")))
                failures += "${type.owner} -> migration codec capability $dep"
        }
        type.calls.forEach { call ->
            val method = call.method.substringBefore('-').substringBefore('$')
            if ((module in setOf("tools", "settings", "security", "storage", "provider", "runtime") ||
                    module=="session" && type.owner.substringBefore('$') != ROOT + "session/AnalysisSessionController") && call.owner.startsWith("kotlinx/coroutines/") &&
                method in setOf("launch", "async", "runBlocking", "CoroutineScope", "MainScope")) {
                failures += "${type.owner} -> independent coroutine lifetime ${call.method}"
            }
            if (call.owner.startsWith("java/lang/invoke/") &&
                !(call.bootstrap && call.method in bootstrapCalls[call.owner].orEmpty())) {
                failures += "${type.owner} -> dynamic invocation ${call.owner}.${call.method}"
            }
            if (call.owner in hostCalls && method !in hostCalls.getValue(call.owner)) {
                failures += "${type.owner} -> forbidden host call ${call.owner}.${call.method}"
            }
            if (call.owner == "android/database/sqlite/SQLiteDatabase" && method !in setOf("rawQuery", "getVersion", "inTransaction")) {
                failures += "${type.owner} -> forbidden SQL capability ${call.method}"
            }
            if (call.owner == "java/lang/Class" && method in setOf("forName", "getDeclaredMethod", "getDeclaredField", "newInstance") ||
                call.owner.endsWith("ClassLoader") || call.owner.startsWith("java/lang/reflect/")) {
                failures += "${type.owner} -> reflection bypass ${call.owner}.${call.method}"
            }
        }
        return failures + AnalysisFeatureBoundaryRules.callViolations(type)
    }

    fun cycles(types: List<InspectedAnalysisClass>): List<String> {
        require(types.isNotEmpty()) { "Cannot validate an empty production scan" }
        val edges = mutableMapOf<String, MutableSet<String>>()
        types.forEach { type ->
            val source = module(type.owner)
            type.dependencies.filter { it.startsWith(ROOT) }.map(::module).filter { it != source }
                .forEach { edges.getOrPut(source) { mutableSetOf() } += it }
        }
        val errors = mutableListOf<String>()
        fun walk(node: String, path: List<String>) {
            if (node in path) { errors += (path + node).joinToString(" -> "); return }
            edges[node].orEmpty().forEach { walk(it, path + node) }
        }
        edges.keys.forEach { walk(it, emptyList()) }
        return errors.distinct()
    }

    private fun module(name: String): String = when {
        AnalysisFeatureBoundaryRules.module(name)!=null -> AnalysisFeatureBoundaryRules.module(name)!!
        name.startsWith(ROOT + "runtime/api/") -> "runtime-api"
        name.startsWith(ROOT + "session/api/") -> "session-api"
        name.startsWith(ROOT + "data/api/") -> "data-api"
        name.startsWith(ROOT + "engine/api/") -> "engine-api"
        name.startsWith(ROOT + "tools/api/") -> "tools-api"
        name.startsWith(ROOT + "provider/api/") -> "provider-api"
        name.startsWith(ROOT + "provider/spi/") -> "provider-spi"
        name.startsWith(ROOT + "settings/api/") -> "settings-api"
        name.startsWith(ROOT + "settings/spi/") -> "settings-spi"
        name.startsWith(ROOT + "security/api/") -> "security-api"
        name.startsWith(ROOT + "security/spi/") -> "security-spi"
        name.startsWith(ROOT + "prompt/api/") -> "prompt-api"
        name.startsWith(ROOT) -> name.removePrefix(ROOT).substringBefore('/')
        else -> "host"
    }

    private fun coroutineLibrary(name: String) = name == "java/util/concurrent/CancellationException" ||
        name.startsWith("kotlinx/coroutines/") && name != "kotlinx/coroutines/GlobalScope"

    private val runtimePorts = setOf("provider/api/CloudModelSession", "provider/api/ModelInput", "provider/api/ModelTurn",
        "provider/api/ModelFinish", "provider/api/TokenUsage", "provider/api/ModelFailure", "provider/api/ModelErrorCode",
        "tools/api/ToolSession", "tools/api/ToolCall", "tools/api/ToolResult", "tools/api/ToolResultStatus",
        "tools/api/ToolSessionException", "tools/api/ToolSessionError", "domain/AnalysisEvidence").map { ROOT + it }.toSet()
    private val sessionPorts = setOf("data/api/SessionGuard", "data/api/LedgerDataVersion", "data/api/LedgerInvalidation",
        "data/api/AnalysisReadException", "domain/SessionToken", "domain/DataGrant", "domain/DateRange", "domain/AnalysisEvidence",
        "settings/api/SettingsReadPort", "settings/api/SettingsState", "settings/api/SelectedAnalysisSettings", "settings/api/AnalysisSettings",
        "provider/api/CloudModelSession", "provider/api/ModelInput", "provider/api/ModelTurn",
        "tools/api/ToolSession", "tools/api/ToolDefinition", "tools/api/ToolCall", "tools/api/ToolResult",
        "tools/api/ToolSessionException", "tools/api/ToolSessionError").map { ROOT + it }.toSet()
    private val preparationPorts = setOf("data/api/SnapshotReader", "domain/AnalysisSnapshot", "domain/SessionPromptContext",
        "provider/api/CloudModelFactory", "tools/api/ToolSessionFactory", "prompt/api/PromptComposer", "settings/api/ModelProfile").map { ROOT + it }.toSet()

    private fun providerTransportLibrary(owner: String, dep: String): Boolean =
        owner.substringBefore('$') in setOf(ROOT + "provider/ModelHttpTransport", ROOT + "provider/ModelHttpPolicy",
            ROOT + "provider/ProviderEndpoint", ROOT + "provider/OneShotJsonBody") &&
            (dep.startsWith("okhttp3/") || dep == "okio/BufferedSink" || dep in setOf("java/net/URI",
                "java/io/ByteArrayOutputStream", "java/io/InputStream", "java/io/IOException", "java/io/InterruptedIOException",
                "java/nio/ByteBuffer", "java/nio/CharBuffer", "java/nio/charset/CharsetDecoder", "java/nio/charset/CodingErrorAction",
                "java/util/concurrent/TimeUnit"))

    private fun pureLibrary(name: String): Boolean =
        (name.startsWith("kotlin/") && !name.startsWith("kotlin/reflect/") && !name.startsWith("kotlin/io/") &&
            !name.startsWith("kotlin/system/") && !name.startsWith("kotlin/concurrent/")) ||
            name in valueTypes || name in bootstrapTypes ||
            name.startsWith("java/time/") || name.startsWith("java/math/") ||
            name.substringBefore('$') in collectionTypes || name.startsWith("org/jetbrains/annotations/")
}
