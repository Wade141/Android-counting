package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.provider.spi.ModelTransport
import com.example.monthlyexpense.analysis.provider.spi.ProtocolWirePolicy
import com.example.monthlyexpense.analysis.settings.api.ApiAuthScheme
import com.example.monthlyexpense.analysis.security.api.*
import com.example.monthlyexpense.analysis.settings.api.ModelProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Only the reader can reach the transport. Optional client/timeout injection is internal/test-only;
 * normal assembly uses defaults (system TLS trust). No logger, cookies, redirects, cache or retry. */
internal class ModelHttpTransport(
    private val credentials: CredentialReader,
    private val baseClient: OkHttpClient?,
    private val timeouts: ModelHttpTimeouts = ModelHttpTimeouts(),
    private val policy: ProtocolWirePolicy = DefaultProtocolWirePolicy()
) : ModelTransport {
    constructor(credentials: CredentialReader) : this(credentials, null, ModelHttpTimeouts())
    constructor(credentials: CredentialReader, policy: ProtocolWirePolicy) : this(credentials, null, ModelHttpTimeouts(),policy)
    private val client by lazy {
        (baseClient ?: OkHttpClient()).newBuilder().apply {
            interceptors().clear(); networkInterceptors().clear()
        }.followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .authenticator(Authenticator.NONE).proxyAuthenticator(Authenticator.NONE).cookieJar(CookieJar.NO_COOKIES).cache(null)
            .connectTimeout(timeouts.connectMillis, TimeUnit.MILLISECONDS).callTimeout(timeouts.callMillis, TimeUnit.MILLISECONDS)
            .readTimeout(timeouts.callMillis, TimeUnit.MILLISECONDS).writeTimeout(timeouts.callMillis, TimeUnit.MILLISECONDS).build()
    }
    override suspend fun post(profile: ModelProfile, suffix: String, bodyJson: String): String {
        try {
            val bytes = bodyJson.toByteArray(Charsets.UTF_8)
            if (bytes.size > 262144) throw ModelFailure(ModelErrorCode.REQUEST_TOO_LARGE)
            val wire = policy.resolve(profile.protocol,profile.authScheme)
            val endpoint = ProviderEndpoint.resolve(profile, suffix,policy)
            val key = credentials.read(profile.id, endpoint.origin)
            if (key == null || !CredentialKeyValidation.isValid(key)) throw ModelFailure(ModelErrorCode.AUTHENTICATION)
            val builder = Request.Builder().url(endpoint.url).header("Accept", "application/json")
                .post(OneShotJsonBody(bytes))
            when(wire.authScheme) {
                ApiAuthScheme.BEARER -> builder.header("Authorization","Bearer $key")
                ApiAuthScheme.X_API_KEY -> builder.header("x-api-key",key)
            }
            wire.anthropicVersion?.let { builder.header("anthropic-version",it) }
            val request = builder.build()
            return execute(client.newCall(request))
        } catch (e: CancellationException) { throw e }
        catch (e: ModelFailure) { throw e }
        catch (_: CredentialException) { throw ModelFailure(ModelErrorCode.AUTHENTICATION) }
        catch (_: Exception) { throw ModelFailure(ModelErrorCode.PROTOCOL) }
    }
    private suspend fun execute(call: Call): String = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        if (!continuation.isActive) return@suspendCancellableCoroutine
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(networkFailure(e))
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.use {
                        val text = ModelHttpPolicy.readBody(it.body)
                        if (!it.isSuccessful) throw ModelHttpPolicy.failure(it.code, text, it.header("Retry-After"))
                        text
                    }
                    if (continuation.isActive) continuation.resume(body)
                } catch (e: ModelFailure) { if (continuation.isActive) continuation.resumeWithException(e) }
                catch (e: IOException) { if (continuation.isActive) continuation.resumeWithException(networkFailure(e)) }
                catch (_: Exception) { if (continuation.isActive) continuation.resumeWithException(ModelFailure(ModelErrorCode.PROTOCOL)) }
            }
        })
    }
    private fun networkFailure(error: IOException) =
        ModelFailure(if (error is InterruptedIOException) ModelErrorCode.TIMEOUT else ModelErrorCode.NETWORK)
}
