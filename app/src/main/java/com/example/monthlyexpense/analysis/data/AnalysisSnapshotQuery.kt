package com.example.monthlyexpense.analysis.data

import android.database.sqlite.SQLiteDatabase
import android.os.CancellationSignal
import com.example.monthlyexpense.analysis.data.api.AnalysisReadError
import com.example.monthlyexpense.analysis.data.api.AnalysisReadException
import com.example.monthlyexpense.analysis.domain.*
import java.time.YearMonth
import java.time.ZoneId

internal data class CapturedLedgerRows(
    val generation: String,
    val records: List<AnalysisExpense>,
    val categories: List<AnalysisCategory>,
    val budgets: Map<YearMonth, Long>
)

/** Fixed SQL only. Caller owns the read-only connection, transaction and restore admission. */
internal class AnalysisSnapshotQuery {
    fun read(db: SQLiteDatabase, grant: DataGrant, zoneId: ZoneId, signal: CancellationSignal, checkActive: () -> Unit): CapturedLedgerRows {
        val dateArgs = arrayOf(
            grant.range.start.atStartOfDay(zoneId).toInstant().toEpochMilli().toString(),
            grant.range.endInclusive.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli().toString()
        )
        val firstMonth = YearMonth.from(grant.range.start).toString()
        val budgetArgs = arrayOf(firstMonth, YearMonth.from(grant.range.endInclusive).toString(), firstMonth)
        checkActive()
        val count = scalar(db, "SELECT COUNT(*) FROM expenses WHERE $DATE_FILTER", dateArgs, signal)
        if (count > MAX_ROWS) tooLarge()
        // Measure UTF-8 in SQLite before loading large values into CursorWindow/JVM memory.
        // Unauthorized notes do not appear even in the byte-count expression.
        val noteBytes = if (grant.allowNotes) " + length(CAST(note AS BLOB))" else ""
        var bytes = scalar(db, "SELECT COALESCE(SUM(length(CAST(category AS BLOB)) + length(CAST(name AS BLOB)) + " +
            "COALESCE(length(CAST(merchant AS BLOB)), 0) + length(CAST(source AS BLOB))$noteBytes), 0) FROM expenses WHERE $DATE_FILTER", dateArgs, signal)
        fun account(extra: Long) { bytes = Math.addExact(bytes, extra); if (bytes > MAX_BYTES) tooLarge() }
        account(0)
        account(scalar(db, "SELECT COALESCE(SUM(length(CAST(category_key AS BLOB)) + length(CAST(name AS BLOB))), 0) FROM categories", emptyArray(), signal))
        account(scalar(db, "SELECT COALESCE(SUM(length(CAST(month_key AS BLOB))), 0) FROM monthly_budgets WHERE $BUDGET_FILTER", budgetArgs, signal))
        account(scalar(db, "SELECT length(CAST(book_generation AS BLOB)) FROM ledger_metadata WHERE singleton = 1", emptyArray(), signal))
        checkActive()
        val records = readExpenses(db, dateArgs, grant.allowNotes, signal, checkActive)
        val categories = db.rawQuery("SELECT category_key, name FROM categories ORDER BY sort_order, category_key", emptyArray(), signal).use { cursor ->
            buildList {
                while (cursor.moveToNext()) { checkActive(); add(AnalysisCategory(cursor.getString(0), cursor.getString(1))) }
            }
        }
        val budgets = db.rawQuery("SELECT month_key, amount_cents FROM monthly_budgets WHERE $BUDGET_FILTER ORDER BY month_key", budgetArgs, signal).use { cursor ->
            buildMap {
                while (cursor.moveToNext()) { checkActive(); put(YearMonth.parse(cursor.getString(0)), cursor.getLong(1)) }
            }
        }
        return CapturedLedgerRows(generation(db, signal), records, categories, budgets)
    }

    fun generation(db: SQLiteDatabase, signal: CancellationSignal): String =
        db.rawQuery("SELECT book_generation FROM ledger_metadata WHERE singleton = 1", emptyArray(), signal).use {
            check(it.moveToFirst()) { "Missing ledger metadata" }
            it.getString(0).also { value -> check(value.isNotEmpty()) { "Missing ledger generation" } }
        }

    private fun readExpenses(db: SQLiteDatabase, args: Array<String>, allowNotes: Boolean, signal: CancellationSignal, checkActive: () -> Unit): List<AnalysisExpense> {
        val noteColumn = if (allowNotes) "note" else "NULL AS note"
        return db.rawQuery("SELECT id, amount_cents, category, name, merchant, $noteColumn, spent_at, source, is_special " +
            "FROM expenses WHERE $DATE_FILTER ORDER BY spent_at DESC, id DESC LIMIT 20001", args, signal).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    checkActive()
                    if (size == MAX_ROWS) tooLarge()
                    add(AnalysisExpense(cursor.getLong(0), cursor.getLong(1), cursor.getString(2), cursor.getString(3),
                        cursor.getString(4), cursor.getString(5), cursor.getLong(6), AnalysisSource.valueOf(cursor.getString(7)), cursor.getInt(8) != 0))
                }
            }
        }
    }

    private fun scalar(db: SQLiteDatabase, sql: String, args: Array<String>, signal: CancellationSignal): Long =
        db.rawQuery(sql, args, signal).use { check(it.moveToFirst()) { "Missing aggregate" }; it.getLong(0) }

    private fun tooLarge(): Nothing = throw AnalysisReadException(AnalysisReadError.SNAPSHOT_TOO_LARGE)

    private companion object {
        const val MAX_ROWS = 20_000
        const val MAX_BYTES = 8L * 1024 * 1024
        const val DATE_FILTER = "spent_at >= ? AND spent_at < ?"
        const val BUDGET_FILTER = "(month_key >= ? AND month_key <= ?) OR month_key = (SELECT MAX(month_key) FROM monthly_budgets WHERE month_key < ?)"
    }
}
