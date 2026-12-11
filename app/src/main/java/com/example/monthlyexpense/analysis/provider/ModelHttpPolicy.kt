package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.api.*
import okhttp3.*
import okio.BufferedSink
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

internal data class ModelHttpTimeouts(val connectMillis: Long = 15_000, val callMillis: Long = 60_000) {
    init { require(connectMillis in 1..15_000 && callMillis in 1..60_000) }
}

/** A one-shot body also prevents OkHttp's 503/Retry-After:0 follow-up path from replaying a POST. */
internal class OneShotJsonBody(private val bytes: ByteArray) : RequestBody() {
    override fun contentType() = JSON
    override fun contentLength() = bytes.size.toLong()
    override fun isOneShot() = true
    override fun writeTo(sink: BufferedSink) { sink.write(bytes) }
    companion object {
        private val JSON = "application/json; charset=utf-8".let { okhttp3.MediaType.Companion.run { it.toMediaType() } }
    }
}

internal object ModelHttpPolicy {
    fun readBody(body: ResponseBody?): String {
        if (body == null) throw ModelFailure(ModelErrorCode.PROTOCOL)
        if (body.contentLength() > 1_048_576) throw ModelFailure(ModelErrorCode.RESPONSE_TOO_LARGE)
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        body.byteStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (bytes.size() + read > 1_048_576) throw ModelFailure(ModelErrorCode.RESPONSE_TOO_LARGE)
                bytes.write(buffer, 0, read)
            }
        }
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
    }
    fun failure(status: Int, body: String, retryAfter: String?): ModelFailure {
        val code = when (status) {
            401, 403 -> ModelErrorCode.AUTHENTICATION
            429 -> ModelErrorCode.RATE_LIMIT
            408 -> ModelErrorCode.TIMEOUT
            413 -> ModelErrorCode.REQUEST_TOO_LARGE
            in 500..599 -> ModelErrorCode.SERVER_ERROR
            400 -> {
                val errorCode = try { ProviderJson.optionalString(ProviderJson.obj(ProviderJson.parse(body), "error"), "code") }
                    catch (_: Exception) { null }
                if (errorCode in setOf("context_length_exceeded", "context_window_exceeded")) ModelErrorCode.CONTEXT_LIMIT
                else ModelErrorCode.PROTOCOL
            }
            else -> ModelErrorCode.PROTOCOL
        }
        val seconds = if (status == 429) retryAfter?.toLongOrNull()?.takeIf { it >= 0 } else null
        return ModelFailure(code, seconds)
    }
}
