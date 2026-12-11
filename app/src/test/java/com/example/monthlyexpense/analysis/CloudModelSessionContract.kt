package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.provider.spi.ModelTransport
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
internal abstract class CloudModelSessionContract {
    protected abstract fun open(transport: ModelTransport): CloudModelSession
    protected abstract fun response(text: String = "done"): String
    @Test fun failureIsSanitized_andPermanentlyClosesSession() = runTest {
        val transport = FakeModelTransport { throw IllegalStateException("secret-auth-body") }
        val session = open(transport)
        try { session.generate(listOf(ModelInput.User("hello"))); fail() } catch (e: ModelFailure) {
            assertEquals(ModelErrorCode.PROTOCOL, e.code); assertNull(e.cause)
            assertFalse(e.toString().contains("secret-auth-body"))
        }
        transport.handler = { response() }
        try { session.generate(listOf(ModelInput.User("retry"))); fail() } catch (e: ModelFailure) {
            assertEquals(ModelErrorCode.SESSION_CLOSED, e.code)
        }
        assertEquals(1, transport.bodies.size)
        session.close(); session.close()
    }
    @Test fun callsAreSerialized_andNormalTurnsCanContinue() = runTest {
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val transport = FakeModelTransport { entered.complete(Unit); release.await(); response() }
        val session = open(transport)
        val first = async { session.generate(listOf(ModelInput.User("first"))) }
        entered.await()
        val second = async { session.generate(listOf(ModelInput.User("second"))) }
        runCurrent(); assertEquals(1, transport.bodies.size)
        release.complete(Unit)
        assertEquals(ModelFinish.COMPLETE, first.await().finish)
        assertEquals(ModelFinish.COMPLETE, second.await().finish)
        assertEquals(2, transport.bodies.size)
    }
    @Test fun cancellationPropagates_andClosesSession() = runTest {
        val entered = CompletableDeferred<Unit>()
        val transport = FakeModelTransport { entered.complete(Unit); awaitCancellation() }
        val session = open(transport)
        val job = async { session.generate(listOf(ModelInput.User("hello"))) }
        entered.await(); job.cancelAndJoin()
        try { session.generate(listOf(ModelInput.User("next"))); fail() } catch (e: ModelFailure) {
            assertEquals(ModelErrorCode.SESSION_CLOSED, e.code)
        }
    }
    @Test fun closeCancelsInFlightGenerate_andIsIdempotent() = runTest {
        val entered = CompletableDeferred<Unit>()
        val session = open(FakeModelTransport { entered.complete(Unit); awaitCancellation() })
        val job = async { session.generate(listOf(ModelInput.User("hello"))) }
        entered.await(); session.close(); session.close()
        try { job.await(); fail() } catch (_: CancellationException) { }
    }
    @Test fun emptyMalformedOrExcessivelyNestedResponse_isProtocolFailure() = runTest {
        for (body in listOf("", "{}", "{'status':'completed'}", """{"x":"bad\q"}""", "[".repeat(80)+"]".repeat(80))) {
            val session = open(FakeModelTransport { body })
            try { session.generate(listOf(ModelInput.User("hello"))); fail(body) }
            catch (e: ModelFailure) { assertEquals(ModelErrorCode.PROTOCOL, e.code) }
        }
    }
    @Test fun usageOmittedStaysNull_andOverlargeInputNeverReachesTransport() = runTest {
        val transport = FakeModelTransport { response() }
        val session = open(transport)
        assertNull(session.generate(listOf(ModelInput.User("hello"))).usage)
        try { session.generate(listOf(ModelInput.User("😀".repeat(4001)))); fail() }
        catch (e: ModelFailure) { assertEquals(ModelErrorCode.REQUEST_TOO_LARGE, e.code) }
        assertEquals(1, transport.bodies.size)
    }
}
