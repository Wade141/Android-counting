package com.example.monthlyexpense.analysis.session
import com.example.monthlyexpense.analysis.domain.SessionToken
import com.example.monthlyexpense.analysis.provider.api.CloudModelSession
import com.example.monthlyexpense.analysis.tools.api.ToolSession
import com.example.monthlyexpense.analysis.session.api.SessionDisplayInfo
internal data class PreparedSession(val token: SessionToken, val displayInfo: SessionDisplayInfo,
    val model: CloudModelSession, val tools: ToolSession)
internal fun PreparedSession.release() {
    releaseSessions(model,tools)
}
/** Cleanup must attempt both owners and cannot replace cancellation with vendor failure text. */
internal fun releaseSessions(model: CloudModelSession?, tools: ToolSession?) {
    try { model?.close() } catch(_: Exception) { /* No vendor error retained. */ }
    finally { try { tools?.close() } catch(_: Exception) { /* No vendor error retained. */ } }
}
