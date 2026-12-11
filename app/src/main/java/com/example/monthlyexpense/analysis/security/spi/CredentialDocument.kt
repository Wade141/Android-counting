package com.example.monthlyexpense.analysis.security.spi

/** Contains encrypted records only. This SPI never accepts a plaintext API key. */
internal interface CredentialDocument {
    suspend fun readCredentials(): ByteArray?
    /** Read-transform-write is serialized by the same owner as settings transactions. */
    suspend fun updateCredentials(transform: (ByteArray?) -> ByteArray)
}
