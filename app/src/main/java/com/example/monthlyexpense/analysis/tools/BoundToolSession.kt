package com.example.monthlyexpense.analysis.tools

import com.example.monthlyexpense.analysis.domain.AnalysisSnapshot
import com.example.monthlyexpense.analysis.engine.api.AnalysisQueryFactory
import com.example.monthlyexpense.analysis.tools.api.*
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal class BoundToolSession(snapshot: AnalysisSnapshot, private val queries: AnalysisQueryFactory,
    registry: AnalysisToolRegistry, private val dispatcher: CoroutineDispatcher) : ToolSession {
    private val lock = Any()
    private var snapshot: AnalysisSnapshot? = snapshot
    private var running = false
    private var turnStarted = false
    private val usedTurns = mutableSetOf<String>()
    private val paging = ToolPaging(snapshot.token.snapshotId)
    private val executor = AnalysisToolExecutor(registry)
    private var evidenceNumber = 0L
    override val definitions = registry.definitions(snapshot.grant)
    override fun callIdentity(call: ToolCall): String = synchronized(lock) {
        requireOpen()
        val args = try { "valid:" + AnalysisToolJson.parse(call.argumentsJson).identity() }
            catch (_: ToolFailure) { "invalid:" + call.argumentsJson }
        "${call.name.length}:${call.name}$args"
    }

    override fun beginTurn(runId: String) = synchronized(lock) {
        requireOpen()
        if (running || runId.isBlank() || !usedTurns.add(runId)) throw ToolSessionException(ToolSessionError.INVALID_TURN)
        turnStarted = true
        paging.newTurn()
    }
    override suspend fun execute(call: ToolCall): ToolResult {
        // Acquire admission before the dispatch suspension, so queued calls own their turn too.
        val captured = synchronized(lock) {
            val current = requireOpen()
            if (!turnStarted || running) throw ToolSessionException(ToolSessionError.INVALID_TURN)
            running = true
            paging.startCall()
            current
        }
        return try {
            withContext(dispatcher) {
                val context = coroutineContext
                val check = { context.ensureActive(); synchronized(lock) { requireOpen(); Unit } }
                val queryPort = queries.bind(captured, check)
                val execution = ToolExecutionContext(captured.token.snapshotId, captured.grant, captured.today, captured.zoneId,
                    captured.createdAt, captured.categories, captured.records.size, queryPort, paging)
                val result = executor.execute(call, execution, "E${evidenceNumber + 1}", check)
                check()
                synchronized(lock) {
                    requireOpen()
                    if (result.evidence != null) { paging.commit(); evidenceNumber++ }
                }
                result
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (session: ToolSessionException) { throw session }
        catch (_: Exception) {
            coroutineContext.ensureActive()
            synchronized(lock) { requireOpen() }
            ToolResult(call.callId, ToolOutputEncoder().error(ToolError.INTERNAL_ERROR), null)
        } finally {
            synchronized(lock) {
                running = false
                paging.startCall()
                if (snapshot == null) paging.clear()
            }
        }
    }
    override fun close() = synchronized(lock) {
        snapshot = null
        usedTurns.clear()
        if (!running) paging.clear()
    }
    private fun requireOpen(): AnalysisSnapshot = snapshot ?: throw ToolSessionException(ToolSessionError.CLOSED)
}
