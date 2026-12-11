package com.example.monthlyexpense.analysis.settings.spi

/** All participating documents must share this transaction owner. Commit is durable or throws;
 * exceptions and cancellation before the commit discard every staged write. No remote IO inside. */
internal interface SettingsTransaction {
    suspend fun <T> commit(action: suspend () -> T): T
    /** Explicit clear-all only: start from empty documents even if old bytes are corrupt. */
    suspend fun <T> reset(action: suspend () -> T): T
}

/** Replacement occurred but directory durability could not be confirmed.
 * Consumers must stop exposing the old Ready state; never assume the update rolled back. */
internal class SettingsCommitUncertainException : Exception("SETTINGS_COMMIT_UNCERTAIN")
