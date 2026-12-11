package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.provider.*
import com.example.monthlyexpense.analysis.security.*
import com.example.monthlyexpense.analysis.security.api.CredentialReader
import com.example.monthlyexpense.analysis.security.spi.CredentialDocument
import com.example.monthlyexpense.analysis.settings.ProfileValidation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class) @Config(sdk = [35], application = android.app.Application::class)
class ProviderOriginBindingTest {
    @Test fun customPathReplacesProtocolSuffixAndStaysUnderRoot() {
        val profile = modelProfile(root = "https://example.com/gateway").copy(apiPath = "/custom/invoke")
        assertEquals("/gateway/custom/invoke", ProviderEndpoint.resolve(profile, "/responses").url.encodedPath)
        for (invalid in listOf("//example.org", "/../outside", "/a?key=value", "https://example.org")) {
            org.junit.Assert.assertNull(ProfileValidation.normalize(profile.copy(apiPath = invalid)))
        }
    }
    @Test fun savedIpv6CredentialsUseTheSameOriginIdentityAsSettings() = runTest {
        for (root in listOf("https://[0:0:0:0:0:0:0:1]/v1", "https://[::1]:8443/v1",
            "https://[2001:DB8:0000:0000:0000:0000:0000:0001]:443/v1")) {
            val profile = requireNotNull(ProfileValidation.normalize(modelProfile(root = root)))
            val document = object : CredentialDocument {
                var bytes: ByteArray? = null
                override suspend fun readCredentials() = bytes
                override suspend fun updateCredentials(transform: (ByteArray?) -> ByteArray) { bytes = transform(bytes) }
            }
            val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val vault = ApiKeyVault(document, CipherKeyProvider { key })
            vault.put(profile.id, profile.origin, "ipv6-synthetic")
            var read = false
            val reader = object : CredentialReader {
                override suspend fun read(profileId: String, origin: String): String? {
                    assertEquals("ipv6-synthetic", vault.read(profileId, origin))
                    assertEquals(profile.origin, origin)
                    read = true
                    throw CancellationException("Stop after credential boundary, before any socket")
                }
            }
            try { ModelHttpTransport(reader).post(profile, "/responses", "{}"); fail() }
            catch (_: CancellationException) { }
            assertTrue(read)
            val endpoint = ProviderEndpoint.resolve(profile, "/responses")
            assertEquals(profile.origin, endpoint.origin)
            assertEquals("/v1/responses", endpoint.url.encodedPath)
        }
    }
}
