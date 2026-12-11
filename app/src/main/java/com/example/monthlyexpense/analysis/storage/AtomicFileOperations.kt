package com.example.monthlyexpense.analysis.storage

import android.system.Os
import android.system.OsConstants
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Internal fault-injection seam; file contents are settings and encrypted records only. */
internal interface AtomicFileOperations {
    fun writeAndSync(staging: File, documents: PrivateDocuments)
    fun replace(staging: File, destination: File)
    fun syncDirectory(directory: File)
}

internal class AndroidAtomicFileOperations : AtomicFileOperations {
    override fun writeAndSync(staging: File, documents: PrivateDocuments) {
        FileOutputStream(staging).use { stream ->
            val output = DataOutputStream(stream)
            output.writeInt(0x41495331)
            fun part(bytes: ByteArray?) {
                require(bytes == null || bytes.size <= 524288)
                output.writeInt(bytes?.size ?: -1)
                if (bytes != null) output.write(bytes)
            }
            part(documents.settings); part(documents.credentials)
            output.flush()
            stream.fd.sync()
        }
    }
    override fun replace(staging: File, destination: File) {
        Files.move(staging.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
    override fun syncDirectory(directory: File) {
        require(directory.isDirectory)
        val descriptor = Os.open(directory.path, OsConstants.O_RDONLY, 0)
        try { Os.fsync(descriptor) } finally { Os.close(descriptor) }
    }
}
