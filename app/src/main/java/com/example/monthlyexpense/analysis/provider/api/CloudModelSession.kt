package com.example.monthlyexpense.analysis.provider.api

interface CloudModelSession {
    /** Serial requests; failure/cancellation/truncation/refusal makes this session unusable. */
    suspend fun generate(inputs: List<ModelInput>): ModelTurn
    /** Idempotent; cancels an in-flight request and drops private protocol history. */
    fun close()
}
