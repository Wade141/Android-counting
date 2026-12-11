package com.example.monthlyexpense.analysis.settings.spi

internal interface SettingsDocument {
    suspend fun readSettings(): ByteArray?
    suspend fun writeSettings(value: ByteArray)
}
