package com.example.monthlyexpense.analysis.session

import com.example.monthlyexpense.analysis.data.api.*
import com.example.monthlyexpense.analysis.domain.SessionToken
import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.tools.api.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class SessionInvalidation { BookRestored, ProfileChanged, GrantChanged, DateChanged, LedgerChanged }
internal class SessionAdmission(val token: SessionToken, private val guard: SessionGuard, private val settings: SettingsReadPort,
    private val revision: Long, private val version: LedgerDataVersion, private val invalidate: (SessionInvalidation)->Unit) {
    fun localReason(): SessionInvalidation? {
        val config=settings.state.value as? SettingsState.Ready
        if(config==null || config.revision!=revision || !config.settings.enabled) return SessionInvalidation.ProfileChanged
        val now=guard.dataVersion()
        return when {
            now.today!=version.today || now.zoneId!=version.zoneId -> SessionInvalidation.DateChanged
            now!=version -> SessionInvalidation.LedgerChanged
            else -> null
        }
    }
    suspend fun check() {
        currentCoroutineContext().ensureActive()
        val reason=localReason() ?: if(!guard.isCurrent(token)) SessionInvalidation.BookRestored else localReason()
        if(reason!=null) reject(reason)
        currentCoroutineContext().ensureActive()
    }
    fun reject(reason: SessionInvalidation): Nothing {
        invalidate(reason)
        throw ToolSessionException(ToolSessionError.STALE_SESSION)
    }
}
