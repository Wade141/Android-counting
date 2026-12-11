package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.security.*
import com.example.monthlyexpense.analysis.security.api.*
import com.example.monthlyexpense.analysis.security.spi.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import javax.crypto.KeyGenerator

class ApiKeyVaultTest {
    private val bytes = MemoryCredentials()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val vault = ApiKeyVault(bytes, CipherKeyProvider { key })
    @Test fun encryptsWithRandomNonce_andSurvivesRecreation() = runTest {
        vault.put("p", "https://api.example.com", "secret-not-in-file")
        val first = bytes.value!!.copyOf()
        assertFalse(first.toString(Charsets.UTF_8).contains("secret-not-in-file"))
        vault.put("p", "https://api.example.com", "secret-not-in-file")
        assertFalse(first.contentEquals(bytes.value))
        assertEquals("secret-not-in-file", ApiKeyVault(bytes, CipherKeyProvider { key }).read("p", "https://api.example.com"))
        assertEquals(setOf("p"), vault.savedProfileIds())
    }
    @Test fun bindsOriginAndProfile_andRejectsTampering() = runTest {
        vault.put("p", "https://api.example.com", "secret")
        try { vault.read("p", "https://other.example.com"); fail() } catch (e: CredentialException) {
            assertEquals("CREDENTIAL_STORAGE_ERROR", e.message); assertNull(e.cause)
        }
        assertNull(vault.read("other", "https://api.example.com"))
        bytes.value = bytes.value!!.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        try { vault.read("p", "https://api.example.com"); fail() } catch (_: CredentialException) { }
    }
    @Test fun invalidReplacement_andEncryptionFailure_preserveOldKey() = runTest {
        vault.put("p", "https://api.example.com", "old-secret")
        for (candidate in listOf("", "  ", "bad\nkey", "x".repeat(8193))) {
            try { vault.put("p", "https://api.example.com", candidate); fail() } catch (_: CredentialException) { }
            assertEquals("old-secret", vault.read("p", "https://api.example.com"))
        }
        val failing = ApiKeyVault(bytes, CipherKeyProvider { throw IllegalStateException("sensitive") })
        try { failing.put("p", "https://api.example.com", "new-secret"); fail() } catch (e: CredentialException) { assertNull(e.cause) }
        assertEquals("old-secret", vault.read("p", "https://api.example.com"))
    }
    @Test fun removeAndClear_deletePersistedCredentials() = runTest {
        vault.put("p", "https://api.example.com", "secret")
        vault.put("q", "https://api.example.com", "second")
        vault.remove("p")
        assertNull(vault.read("p", "https://api.example.com"))
        vault.clear()
        assertTrue(vault.savedProfileIds().isEmpty())
        assertNull(vault.read("q", "https://api.example.com"))
    }
    @Test fun cancellationPropagates() = runTest {
        val cancelled = ApiKeyVault(bytes, CipherKeyProvider { throw kotlinx.coroutines.CancellationException() })
        try { cancelled.put("p", "https://api.example.com", "secret"); fail() } catch (_: kotlinx.coroutines.CancellationException) { }
        assertNull(bytes.value)
    }
    @Test fun changingStoredProfileIdCannotMoveCiphertextToAnotherProfile() = runTest {
        vault.put("p", "https://api.example.com", "secret")
        val encoded = bytes.value!!.copyOf()
        assertEquals('p'.code.toByte(), encoded[10])
        encoded[10] = 'q'.code.toByte()
        bytes.value = encoded
        try { vault.read("q", "https://api.example.com"); fail() } catch (_: CredentialException) { }
    }
    private class MemoryCredentials : CredentialDocument {
        var value: ByteArray? = null
        override suspend fun readCredentials() = value?.copyOf()
        override suspend fun updateCredentials(transform: (ByteArray?) -> ByteArray) { value = transform(value?.copyOf()).copyOf() }
    }
}
