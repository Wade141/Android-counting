package com.example.monthlyexpense.analysis.storage

import android.content.Context
import com.example.monthlyexpense.analysis.settings.spi.SettingsDocument
import com.example.monthlyexpense.analysis.settings.spi.SettingsTransaction
import com.example.monthlyexpense.analysis.security.spi.CredentialDocument
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** One application-scoped instance shared by the settings store, vault and transaction coordinator.
 * Caller chooses an IO dispatcher. Construction performs no file reads or writes. */
internal class AtomicAnalysisStorage private constructor(file: () -> File, operations: AtomicFileOperations) :
    SettingsDocument, CredentialDocument, SettingsTransaction {
    constructor(file: File, operations: AtomicFileOperations = AndroidAtomicFileOperations()) : this({ file },operations)
    constructor(context: Context) : this({ File(context.noBackupFilesDir, "analysis-private-v1.bin") },AndroidAtomicFileOperations())
    private val disk by lazy { PrivateDocumentFile(file(), operations) }
    private val mutex = Mutex()

    override suspend fun <T> commit(action: suspend () -> T): T {
        val current = currentCoroutineContext()[Transaction]
        if (current?.owner === this) return action()
        return execute(false, action)
    }
    override suspend fun <T> reset(action: suspend () -> T): T {
        check(currentCoroutineContext()[Transaction]?.owner !== this)
        return execute(true, action)
    }
    private suspend fun <T> execute(reset: Boolean, action: suspend () -> T): T =
        mutex.withLock {
            val tx = Transaction(this, if (reset) PrivateDocuments(null, null) else disk.read())
            val result = withContext(tx) { action() }
            currentCoroutineContext().ensureActive()
            if (tx.changed) disk.write(tx.documents)
            result
        }
    override suspend fun readSettings(): ByteArray? = commit { transaction().documents.settings?.copyOf() }
    override suspend fun readCredentials(): ByteArray? = commit { transaction().documents.credentials?.copyOf() }
    override suspend fun writeSettings(value: ByteArray) = commit {
        val tx = transaction()
        tx.documents = tx.documents.copy(settings = value.copyOf()); tx.changed = true
    }
    override suspend fun updateCredentials(transform: (ByteArray?) -> ByteArray) = commit {
        val tx = transaction()
        val updated = transform(tx.documents.credentials?.copyOf())
        tx.documents = tx.documents.copy(credentials = updated.copyOf()); tx.changed = true
    }
    private suspend fun transaction(): Transaction = requireNotNull(currentCoroutineContext()[Transaction]).also { check(it.owner === this) }
    private class Transaction(val owner: AtomicAnalysisStorage, var documents: PrivateDocuments) :
        AbstractCoroutineContextElement(Key) {
        var changed = false
        companion object Key : CoroutineContext.Key<Transaction>
    }
}
