package com.example.monthlyexpense.analysis.security.api

interface CredentialWriter {
    suspend fun put(profileId: String, origin: String, key: String)
    suspend fun remove(profileId: String)
    suspend fun clear()
}
/** Existence is not a successful remote authentication or a decryption test. */
interface CredentialMetadata { suspend fun savedProfileIds(): Set<String> }

/** Header-safe candidate validation only; no vendor authentication is implied. */
object CredentialKeyValidation {
    fun isValid(key: String): Boolean = key.length in 1..8192 && key.all { it.code in 33..126 }
}
