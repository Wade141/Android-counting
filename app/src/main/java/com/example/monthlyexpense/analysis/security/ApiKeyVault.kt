package com.example.monthlyexpense.analysis.security

import com.example.monthlyexpense.analysis.security.api.*
import com.example.monthlyexpense.analysis.security.spi.CredentialDocument
import kotlinx.coroutines.CancellationException
import java.net.URI
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/** Internal implementation; consumers receive reader OR writer, never this class. */
internal class ApiKeyVault(
    private val document: CredentialDocument, private val keyProvider: CipherKeyProvider
) : CredentialReader, CredentialWriter, CredentialMetadata {
    override suspend fun read(profileId: String, origin: String): String? = safe {
        validateIdentity(profileId, origin)
        val record = CredentialCodec.decode(document.readCredentials())[profileId] ?: return@safe null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keyProvider.get(), GCMParameterSpec(128, record.nonce))
        cipher.updateAAD(aad(profileId, origin))
        val plaintext = cipher.doFinal(record.ciphertext)
        try { plaintext.toString(Charsets.UTF_8).also { require(CredentialKeyValidation.isValid(it)) } }
        finally { plaintext.fill(0) }
    }

    override suspend fun put(profileId: String, origin: String, key: String) = safe {
        require(CredentialKeyValidation.isValid(key))
        validateIdentity(profileId, origin)
        document.updateCredentials { current ->
            val records = CredentialCodec.decode(current)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, keyProvider.get())
            cipher.updateAAD(aad(profileId, origin))
            val plaintext = key.toByteArray(Charsets.UTF_8)
            val encrypted = try { cipher.doFinal(plaintext) } finally { plaintext.fill(0) }
            require(cipher.iv.size == 12)
            records[profileId] = CipherRecord(cipher.iv, encrypted)
            CredentialCodec.encode(records)
        }
    }

    override suspend fun remove(profileId: String) = safe {
        document.updateCredentials { current ->
            val records = CredentialCodec.decode(current)
            records.remove(profileId)
            CredentialCodec.encode(records)
        }
    }
    override suspend fun clear() = safe { document.updateCredentials { CredentialCodec.encode(emptyMap()) } }
    override suspend fun savedProfileIds(): Set<String> = safe { CredentialCodec.decode(document.readCredentials()).keys.toSet() }

    private suspend fun <T> safe(action: suspend () -> T): T =
        try { action() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { throw CredentialException() }
    private fun aad(id: String, origin: String): ByteArray = "analysis-api-key-v1\u0000$id\u0000$origin".toByteArray(Charsets.UTF_8)
    private fun validateIdentity(id: String, origin: String) {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        val uri = URI(origin)
        require(uri.scheme == "https" && !uri.host.isNullOrEmpty() && uri.rawUserInfo == null &&
            uri.rawQuery == null && uri.rawFragment == null && uri.rawPath.isNullOrEmpty() &&
            (uri.port == -1 || uri.port in 1..65535))
    }
}
