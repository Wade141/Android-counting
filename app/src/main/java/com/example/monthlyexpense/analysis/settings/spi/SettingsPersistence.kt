package com.example.monthlyexpense.analysis.settings.spi

import com.example.monthlyexpense.analysis.settings.api.AnalysisSettings

internal interface SettingsPersistence {
    suspend fun load(): AnalysisSettings
    suspend fun save(settings: AnalysisSettings)
}
