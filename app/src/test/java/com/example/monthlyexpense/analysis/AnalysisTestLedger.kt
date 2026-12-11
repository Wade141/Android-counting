package com.example.monthlyexpense.analysis

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.monthlyexpense.ExpenseDatabaseHelper
import com.example.monthlyexpense.budget.BudgetSettings
import com.example.monthlyexpense.data.ForegroundPersistenceCoordinator
import com.example.monthlyexpense.data.ForegroundSettingsBaseline
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal class AnalysisTestLedger : AutoCloseable {
    val context: Context = ApplicationProvider.getApplicationContext()
    val helper: ExpenseDatabaseHelper
    val budget: BudgetSettings
    val coordinator = ForegroundPersistenceCoordinator(ForegroundSettingsBaseline(false, false, false))

    init {
        context.deleteDatabase("expenses.db")
        context.getSharedPreferences(BudgetSettings.PREFERENCES_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        helper = ExpenseDatabaseHelper(context)
        helper.writableDatabase // Fixture setup owns schema creation; analysis must not.
        budget = BudgetSettings(context)
    }

    fun add(
        at: String = "2026-10-10T12:00:00Z",
        archived: Boolean = false,
        name: String = "Lunch",
        note: String = "private note",
        special: Boolean = false,
        source: String = "MANUAL"
    ) {
        val instant = Instant.parse(at)
        helper.writableDatabase.execSQL(
            "INSERT INTO expenses(amount_cents, category, name, note, spent_at, month_key, archived, source, merchant, is_special) " +
                "VALUES(1234, 'FOOD', ?, ?, ?, ?, ?, ?, 'merchant', ?)",
            arrayOf(name, note, instant.toEpochMilli(), at.substring(0, 7), if (archived) 1 else 0, source, if (special) 1 else 0)
        )
    }

    fun addMany(count: Int, name: String = "x", note: String = "") {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            repeat(count) { add(name = name, note = note) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun businessRows(): Map<String, List<List<String?>>> =
        listOf("expenses", "categories", "monthly_budgets", "ledger_metadata").associateWith { table ->
            helper.readableDatabase.rawQuery("SELECT * FROM $table ORDER BY 1", null).use { cursor ->
                buildList { while (cursor.moveToNext()) add((0 until cursor.columnCount).map(cursor::getString)) }
            }
        }

    override fun close() {
        helper.close()
        context.deleteDatabase("expenses.db")
    }

    companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 10, 22)
        val ZONE: ZoneId = ZoneId.of("UTC")
    }
}
