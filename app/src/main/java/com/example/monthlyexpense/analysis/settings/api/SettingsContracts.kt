package com.example.monthlyexpense.analysis.settings.api

import kotlinx.coroutines.flow.StateFlow

data class AnalysisSettings(
    val profiles: List<ModelProfile>, val activeProfileId: String?, val userPrompt: String, val enabled: Boolean
)
data class SelectedAnalysisSettings(val profile: ModelProfile, val userPrompt: String, val revision: Long)
enum class SettingsErrorCode { INVALID_PROFILE, INVALID_PROMPT, KEY_REQUIRED, PROFILE_NOT_FOUND, STORAGE_ERROR }
sealed interface SettingsSaveResult {
    data object Saved : SettingsSaveResult
    data class Invalid(val code: SettingsErrorCode) : SettingsSaveResult
    data object StorageFailed : SettingsSaveResult
}
class SettingsReadException(val code: SettingsErrorCode) : Exception(code.name)
interface SettingsReadPort {
    val state: StateFlow<SettingsState>
    suspend fun selected(): SelectedAnalysisSettings?
}
interface SettingsLoader { suspend fun initialize() }
interface SettingsCommands {
    suspend fun saveProfile(profile: ModelProfile, replacementKey: String?): SettingsSaveResult
    suspend fun activateProfile(id: String): SettingsSaveResult
    suspend fun removeProfile(id: String): SettingsSaveResult
    suspend fun savePrompt(text: String): SettingsSaveResult
    suspend fun setEnabled(enabled: Boolean): SettingsSaveResult
    suspend fun clearAll(): SettingsSaveResult
}
