package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.data.api.LedgerInvalidation
import com.example.monthlyexpense.analysis.domain.DataGrant
import com.example.monthlyexpense.analysis.provider.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.runtime.*
import com.example.monthlyexpense.analysis.settings.api.ApiProtocol
import com.example.monthlyexpense.analysis.security.api.CredentialReader
import com.example.monthlyexpense.analysis.session.*
import com.example.monthlyexpense.analysis.session.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.*
import okhttp3.mockwebserver.*
import okhttp3.tls.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** Local TLS only; exercises the real provider and HTTP cancellation beneath the session fences. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class AnalysisAgentHttpLifecycleTest {
    @Test fun restoreWhileHttpWaitsCancelsCallAndDropsSnapshotSession() = runBlocking {
        for(protocol in ApiProtocol.entries) exercise(restore=true,protocol)
    }
    @Test fun authenticationFailureDoesNotRetryAndExposesNoCredentialOrVendorBody() = runBlocking {
        for(protocol in ApiProtocol.entries) exercise(restore=false,protocol)
    }
    private suspend fun exercise(restore:Boolean,protocol:ApiProtocol) {
        val certificate=HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1").build()
        val server=MockWebServer()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(),false)
        server.start()
        val trust=HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val cancelled=CompletableDeferred<Unit>()
        val client=OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(),trust.trustManager)
            .eventListener(object:EventListener() { override fun canceled(call:Call) { cancelled.complete(Unit) } }).build()
        val profile=modelProfile(protocol,root=server.url("/v1").toString())
        val reader=object:CredentialReader {
            override suspend fun read(profileId:String,origin:String):String {
                assertEquals(profile.origin,origin); return "synthetic-t5-secret"
            }
        }
        val guard=TestGuard(); val tools=CountingTools()
        val factory=DefaultCloudModelFactory(ModelHttpTransport(reader,client))
        val failure=CompletableDeferred<ModelErrorCode>()
        val controller=AnalysisSessionController(SessionPreparer { _,_->
            val delegate=factory.open(profile,"synthetic prompt",tools.definitions)
            prepared(object:CloudModelSession {
                override suspend fun generate(inputs:List<ModelInput>):ModelTurn = try { delegate.generate(inputs) }
                    catch(error:ModelFailure) { failure.complete(error.code); throw error }
                override fun close()=delegate.close()
            },tools)
        },guard,TestSettings(),AnalysisAgentRuntime(RunLimits(),agentClock))
        val lifetime=SupervisorJob(); val scope=CoroutineScope(Dispatchers.Default+lifetime)
        try {
            server.enqueue(if(restore) MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                else MockResponse().setResponseCode(401).setBody("private vendor body synthetic-t5-secret"))
            controller.activate(scope)
            assertEquals(SessionCommandResult.Accepted,controller.startNewSession(DataGrant(QueryFixtures.range,false,false)))
            assertEquals(SessionCommandResult.Accepted,controller.send("synthetic question"))
            val request=withContext(Dispatchers.IO) { server.takeRequest(5,TimeUnit.SECONDS) }
            if(request==null) fail("No HTTP request; failure=${withTimeout(1000) { failure.await() }}; state=${controller.state.value}")
            assertEquals("Bearer synthetic-t5-secret",request!!.getHeader("Authorization"))
            assertFalse(request.body.readUtf8().contains("synthetic-t5-secret"))
            if(restore) {
                guard.current=false; guard.invalidations.emit(LedgerInvalidation.BOOK_RESTORED)
                withTimeout(5000) { cancelled.await() }
            }
            withTimeout(5000) {
                controller.state.first { it.status==if(restore) AnalysisSessionStatus.DataChanged else AnalysisSessionStatus.Failed }
                // Completion of transport cancellation precedes resource disposal.
                while(tools.closed==0) delay(10)
            }
            assertEquals(1,tools.closed); assertEquals(1,server.requestCount)
            val state=controller.state.value
            assertFalse(state.toString().contains("synthetic-t5-secret")); assertFalse(state.toString().contains("private vendor"))
            assertFalse(state.messages.any { it.role==DisplayRole.ASSISTANT })
            if(restore) { assertTrue(state.messages.isEmpty()); assertNull(state.sessionInfo) }
            else assertEquals(SessionFailureCode.MODEL_FAILED,state.failure!!.code)
            assertTrue(controller.send("no automatic retry") is SessionCommandResult.Rejected)
            assertEquals(1,server.requestCount)
        } finally {
            controller.close(); lifetime.cancelAndJoin()
            server.shutdown(); client.connectionPool.evictAll(); client.dispatcher.executorService.shutdown()
        }
    }
}
