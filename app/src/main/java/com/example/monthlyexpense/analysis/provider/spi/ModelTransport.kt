package com.example.monthlyexpense.analysis.provider.spi

import com.example.monthlyexpense.analysis.settings.api.ModelProfile

internal interface ModelTransport {
    suspend fun post(profile: ModelProfile, suffix: String, bodyJson: String): String
}
