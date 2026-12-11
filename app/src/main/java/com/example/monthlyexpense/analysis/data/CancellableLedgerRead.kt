package com.example.monthlyexpense.analysis.data

import android.os.CancellationSignal
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Bridges cancellation to a blocking SQLite call without starting an independent coroutine. */
internal suspend fun <T> cancellableLedgerRead(block: (CancellationSignal, () -> Unit) -> T): T =
    suspendCancellableCoroutine { continuation ->
        val signal = CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        try {
            continuation.context.ensureActive()
            val result = block(signal) { continuation.context.ensureActive() }
            continuation.context.ensureActive()
            continuation.resume(result)
        } catch (error: Exception) {
            continuation.resumeWithException(error)
        }
    }
