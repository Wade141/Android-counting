package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.security.api.CredentialReader

/** Probe-only, short-lived holder. Never retained by a normal CloudModelFactory or settings. */
internal class CandidateCredentialReader(private val id: String, private val expectedOrigin: String, key: String) : CredentialReader {
    private var candidate: String? = key
    override suspend fun read(profileId: String, origin: String): String? =
        if (profileId == id && origin == expectedOrigin) candidate else null
    fun clear() { candidate = null }
}
