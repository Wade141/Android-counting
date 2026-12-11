package com.example.monthlyexpense.analysis.tools

import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.tools.api.*
import kotlinx.coroutines.CancellationException

internal class AnalysisToolExecutor(private val registry: AnalysisToolRegistry,
    private val projector: EvidenceProjector = EvidenceProjector(), private val encoder: ToolOutputEncoder = ToolOutputEncoder()) {
    fun execute(call: ToolCall, context: ToolExecutionContext, evidenceId: String, check: () -> Unit): ToolResult {
        try {
            check()
            val handler = registry.find(call.name) ?: throw ToolFailure(ToolError.UNKNOWN_TOOL)
            val arguments = AnalysisToolJson.parse(call.argumentsJson)
            val prepared = handler.prepare(arguments, context)
            if ((handler.requiresDetails || prepared.requiresDetails) && !context.grant.allowDetails) throw ToolFailure(ToolError.PERMISSION_DENIED)
            val payload = projector.project(prepared.execute(), context.grant)
            check()
            val evidence = AnalysisEvidence(evidenceId, call.name, context.snapshotId,
                "${call.name}: ${payload.metadata.range.start}..${payload.metadata.range.endInclusive} ${payload.metadata.scope}", payload)
            return ToolResult(call.callId, encoder.encode(evidence), evidence)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (session: ToolSessionException) { throw session }
        catch (failure: ToolFailure) { return ToolResult(call.callId, encoder.error(failure.code), null, failure.code.status()) }
        catch (failure: AnalysisQueryException) {
            val code = when (failure.code) {
                QueryErrorCode.INVALID_QUERY -> ToolError.INVALID_ARGUMENT
                QueryErrorCode.OUT_OF_RANGE -> ToolError.OUT_OF_SCOPE
                QueryErrorCode.AMOUNT_OVERFLOW -> ToolError.AMOUNT_OVERFLOW
                QueryErrorCode.LIMIT_EXCEEDED -> ToolError.LIMIT_EXCEEDED
            }
            return ToolResult(call.callId, encoder.error(code), null, code.status())
        } catch (_: Exception) {
            check()
            return ToolResult(call.callId, encoder.error(ToolError.INTERNAL_ERROR), null)
        }
    }
}
