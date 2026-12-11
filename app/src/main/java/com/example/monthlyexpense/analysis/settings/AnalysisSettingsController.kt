package com.example.monthlyexpense.analysis.settings

import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.settings.spi.*
import com.example.monthlyexpense.analysis.security.api.*
import com.example.monthlyexpense.analysis.prompt.api.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Collections

/** Owns settings state only. It cannot read a credential, probe a model, or build a prompt. */
internal class AnalysisSettingsController(
    private val persistence: SettingsPersistence,
    private val credentials: CredentialWriter,
    private val metadata: CredentialMetadata,
    private val prompt: PromptComposer,
    private val transaction: SettingsTransaction
) : SettingsReadPort, SettingsCommands, SettingsLoader {
    private val mutableState = MutableStateFlow<SettingsState>(SettingsState.Loading)
    override val state = mutableState.asStateFlow()
    private val mutex = Mutex()
    private var lastPublishedRevision = 0L

    override suspend fun initialize() = mutex.withLock { loadIfNeeded() }
    override suspend fun selected(): SelectedAnalysisSettings? = mutex.withLock {
        loadIfNeeded()
        val ready = mutableState.value as? SettingsState.Ready ?: throw SettingsReadException(SettingsErrorCode.STORAGE_ERROR)
        val settings = ready.settings
        if (!settings.enabled) return@withLock null
        val profile = settings.profiles.find { it.id == settings.activeProfileId } ?: return@withLock null
        if (profile.id !in ready.savedCredentialProfileIds) throw SettingsReadException(SettingsErrorCode.KEY_REQUIRED)
        SelectedAnalysisSettings(profile, settings.userPrompt, ready.revision)
    }

    override suspend fun saveProfile(profile: ModelProfile, replacementKey: String?): SettingsSaveResult = update { old ->
        val normalized = ProfileValidation.normalize(profile) ?: return@update invalid(SettingsErrorCode.INVALID_PROFILE)
        val previous = old.settings.profiles.find { it.id == normalized.id }
        if (previous == null && old.settings.profiles.size >= 20) return@update invalid(SettingsErrorCode.INVALID_PROFILE)
        if (replacementKey != null && !CredentialKeyValidation.isValid(replacementKey) ||
            replacementKey == null && (normalized.id !in old.savedCredentialProfileIds || previous?.origin != normalized.origin))
            return@update invalid(SettingsErrorCode.KEY_REQUIRED)
        val candidate = normalized.copy(revision = previous?.revision ?: 0)
        // An explicit save also upgrades a legacy document; loading never writes it back.
        if (candidate == previous && replacementKey == null) return@update persist(old, old.settings)
        val revision = try { Math.addExact(previous?.revision ?: 0, 1) }
            catch (_: ArithmeticException) { return@update invalid(SettingsErrorCode.INVALID_PROFILE) }
        val saved = normalized.copy(revision = revision)
        val profiles = old.settings.profiles.filterNot { it.id == saved.id } + saved
        persist(old, old.settings.copy(profiles = profiles)) {
            if (replacementKey != null) credentials.put(saved.id, saved.origin, replacementKey)
        }
    }
    override suspend fun activateProfile(id: String): SettingsSaveResult = update { old ->
        if (old.settings.profiles.none { it.id == id }) return@update invalid(SettingsErrorCode.PROFILE_NOT_FOUND)
        if (id !in old.savedCredentialProfileIds) return@update invalid(SettingsErrorCode.KEY_REQUIRED)
        persist(old, old.settings.copy(activeProfileId = id))
    }
    override suspend fun removeProfile(id: String): SettingsSaveResult = update { old ->
        if (old.settings.profiles.none { it.id == id }) return@update invalid(SettingsErrorCode.PROFILE_NOT_FOUND)
        persist(old, old.settings.copy(profiles = old.settings.profiles.filterNot { it.id == id },
            activeProfileId = old.settings.activeProfileId?.takeUnless { it == id })) { credentials.remove(id) }
    }
    override suspend fun savePrompt(text: String): SettingsSaveResult = update { old ->
        if (prompt.validateUserPrompt(text) != PromptValidation.Valid) return@update invalid(SettingsErrorCode.INVALID_PROMPT)
        persist(old, old.settings.copy(userPrompt = text))
    }
    override suspend fun setEnabled(enabled: Boolean): SettingsSaveResult = update { old ->
        persist(old, old.settings.copy(enabled = enabled))
    }
    override suspend fun clearAll(): SettingsSaveResult = mutex.withLock {
        try {
            val revision = Math.addExact(lastPublishedRevision, 1)
            val next = transaction.reset {
                val defaults = AnalysisSettingsStore.defaults()
                persistence.save(defaults)
                credentials.clear()
                freeze(defaults, revision, metadata.savedProfileIds())
            }
            lastPublishedRevision = revision
            mutableState.value = next
            SettingsSaveResult.Saved
        } catch (e: CancellationException) { throw e }
        catch (_: SettingsCommitUncertainException) { uncertainCommit() }
        catch (_: Exception) { SettingsSaveResult.StorageFailed }
    }

    private suspend fun loadIfNeeded() {
        if (mutableState.value != SettingsState.Loading) return
        try {
            val loaded = transaction.commit {
                val settings = persistence.load()
                require(settings.profiles.size <= 20 && settings.profiles.all { it.revision > 0 && ProfileValidation.normalize(it) == it })
                require(settings.profiles.map { it.id }.distinct().size == settings.profiles.size)
                require(settings.activeProfileId == null || settings.profiles.any { it.id == settings.activeProfileId })
                require(prompt.validateUserPrompt(settings.userPrompt) == PromptValidation.Valid)
                freeze(settings, 0, metadata.savedProfileIds())
            }
            mutableState.value = loaded
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { mutableState.value = SettingsState.Failed(SettingsErrorCode.STORAGE_ERROR) }
    }

    private suspend fun update(action: suspend (SettingsState.Ready) -> SettingsSaveResult): SettingsSaveResult = mutex.withLock {
        loadIfNeeded()
        val ready = mutableState.value as? SettingsState.Ready ?: return@withLock SettingsSaveResult.StorageFailed
        try { action(ready) }
        catch (e: CancellationException) { throw e }
        catch (_: SettingsCommitUncertainException) { uncertainCommit() }
        catch (_: Exception) { SettingsSaveResult.StorageFailed }
    }
    private suspend fun persist(old: SettingsState.Ready, settings: AnalysisSettings, writeKey: suspend () -> Unit = {}): SettingsSaveResult {
        val revision = Math.addExact(old.revision, 1)
        val next = transaction.commit {
            persistence.save(settings)
            writeKey()
            freeze(settings, revision, metadata.savedProfileIds())
        }
        lastPublishedRevision = revision
        mutableState.value = next
        return SettingsSaveResult.Saved
    }
    private fun freeze(settings: AnalysisSettings, revision: Long, ids: Set<String>) =
        SettingsState.Ready(settings.copy(profiles = Collections.unmodifiableList(ArrayList(settings.profiles))),
            revision, Collections.unmodifiableSet(LinkedHashSet(ids)))
    private fun invalid(code: SettingsErrorCode) = SettingsSaveResult.Invalid(code)
    private fun uncertainCommit(): SettingsSaveResult {
        mutableState.value = SettingsState.Failed(SettingsErrorCode.STORAGE_ERROR)
        return SettingsSaveResult.StorageFailed
    }
}
