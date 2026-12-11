package com.example.monthlyexpense.analysis.tools

import com.example.monthlyexpense.analysis.domain.*
import java.util.UUID

/** Session-owned cursors; an execution stages new cursors and disclosure until encoding succeeds. */
internal class ToolPaging(private val snapshotId: String) {
    private data class Cursor(val snapshotId: String, val filter: AnalysisFilter, val scope: ExpenseScope, val offset: Int)
    private val cursors = mutableMapOf<String, Cursor>()
    private val staged = mutableMapOf<String, Cursor>()
    private var disclosed = 0
    private var stagedCount = 0
    fun newTurn() { disclosed = 0 }
    fun startCall() { staged.clear(); stagedCount = 0 }
    fun offset(cursor: String?, filter: AnalysisFilter, scope: ExpenseScope): Int {
        if (cursor == null) return 0
        val value = cursors[cursor] ?: throw ToolFailure(ToolError.INVALID_CURSOR)
        if (value.snapshotId != snapshotId || value.filter != filter || value.scope != scope) throw ToolFailure(ToolError.INVALID_CURSOR)
        return value.offset
    }
    fun page(filter: AnalysisFilter, scope: ExpenseScope, result: SearchResult): String? {
        if (disclosed + result.items.size > 200) throw ToolFailure(ToolError.LIMIT_EXCEEDED)
        stagedCount = result.items.size
        return result.nextOffset?.let { offset ->
            UUID.randomUUID().toString().also { staged[it] = Cursor(snapshotId, filter, scope, offset) }
        }
    }
    fun commit() { disclosed += stagedCount; cursors.putAll(staged); startCall() }
    fun clear() { cursors.clear(); startCall(); disclosed = 0 }
}
