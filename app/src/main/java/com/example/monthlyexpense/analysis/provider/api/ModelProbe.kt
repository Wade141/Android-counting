package com.example.monthlyexpense.analysis.provider.api

import com.example.monthlyexpense.analysis.settings.api.ModelProfile

interface ModelProbe {
    suspend fun test(profile: ModelProfile, candidateKey: String? = null): ProbeResult
}
