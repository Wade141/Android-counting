package com.example.monthlyexpense.analysis.settings.api

sealed interface SettingsState {
    data object Loading : SettingsState
    data class Ready(val settings: AnalysisSettings, val revision: Long, val savedCredentialProfileIds: Set<String>) : SettingsState
    data class Failed(val code: SettingsErrorCode) : SettingsState
}
