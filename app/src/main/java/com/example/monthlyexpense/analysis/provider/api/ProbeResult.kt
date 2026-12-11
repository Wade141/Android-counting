package com.example.monthlyexpense.analysis.provider.api

sealed interface ProbeResult {
    data object Supported : ProbeResult
    data object Unsupported : ProbeResult
    data class Failed(val code: ModelErrorCode) : ProbeResult
}
