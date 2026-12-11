package com.example.monthlyexpense.analysis.settings

import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.settings.spi.*
import com.example.monthlyexpense.analysis.prompt.api.PromptDefaults
import kotlinx.coroutines.CancellationException

internal class AnalysisSettingsStore(private val document: SettingsDocument) : SettingsPersistence {
    private val codec = SettingsDocumentCodec()
    override suspend fun load(): AnalysisSettings = sanitized {
        document.readSettings()?.let(codec::decode) ?: defaults()
    }
    override suspend fun save(settings: AnalysisSettings) = sanitized {
        document.writeSettings(codec.encode(settings))
    }
    private suspend fun <T> sanitized(action: suspend () -> T): T = try { action() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { throw SettingsReadException(SettingsErrorCode.STORAGE_ERROR) }
    companion object {
        fun defaults() = AnalysisSettings(emptyList(), null, PromptDefaults.USER_PROMPT, false)
    }
}
