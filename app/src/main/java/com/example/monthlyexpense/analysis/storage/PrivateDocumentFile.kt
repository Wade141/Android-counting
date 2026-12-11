package com.example.monthlyexpense.analysis.storage

import java.io.*
import com.example.monthlyexpense.analysis.settings.spi.SettingsCommitUncertainException

internal data class PrivateDocuments(val settings: ByteArray?, val credentials: ByteArray?)

/** One file, so settings and encrypted credentials have one atomic commit point.
 * Kept under noBackupFilesDir by assembly; neither document enters ledger export. */
internal class PrivateDocumentFile(private val file: File, private val operations: AtomicFileOperations) {
    fun read(): PrivateDocuments {
        if (!file.exists()) return PrivateDocuments(null, null)
        require(file.length() <= 1048576)
        return DataInputStream(FileInputStream(file)).use { input ->
            require(input.readInt() == 0x41495331)
            fun part(): ByteArray? {
                val length = input.readInt()
                if (length == -1) return null
                require(length in 0..524288)
                return ByteArray(length).also(input::readFully)
            }
            val result = PrivateDocuments(part(), part())
            require(input.read() == -1)
            result
        }
    }
    fun write(documents: PrivateDocuments) {
        val parent = requireNotNull(file.parentFile)
        check(parent.isDirectory || parent.mkdirs())
        // A fixed private staging name is overwritten on the next write after a process crash.
        // Explicit clear-all thus removes any interrupted document as well as the live records.
        val staging = File(parent, file.name + ".pending")
        try {
            operations.writeAndSync(staging, documents)
            // No non-atomic fallback: unsupported/failed replacement reports storage failure.
            operations.replace(staging, file)
            try { operations.syncDirectory(parent) }
            catch (_: Exception) { throw SettingsCommitUncertainException() }
        } finally { staging.delete() }
    }
}
