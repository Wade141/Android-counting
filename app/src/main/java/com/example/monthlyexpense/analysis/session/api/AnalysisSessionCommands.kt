package com.example.monthlyexpense.analysis.session.api
import com.example.monthlyexpense.analysis.domain.DataGrant
interface AnalysisSessionCommands {
    suspend fun startNewSession(grant: DataGrant): SessionCommandResult
    fun send(question: String): SessionCommandResult
    fun cancel()
    /** Cancel and forget this conversation; keeps the lifecycle binding and model settings intact. */
    fun clearSession()
}
