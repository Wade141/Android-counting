package com.example.monthlyexpense.analysis.security.api

interface CredentialReader {
    /** Origin is canonical HTTPS origin, never the API path. Authentication failure throws. */
    suspend fun read(profileId: String, origin: String): String?
}
class CredentialException : Exception("CREDENTIAL_STORAGE_ERROR")
