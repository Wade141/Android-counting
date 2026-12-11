package com.google.android.datatransport.runtime.backends

import android.app.Application
import android.app.job.JobScheduler
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.android.datatransport.Encoding
import com.google.android.datatransport.Event
import com.google.android.datatransport.cct.CCTDestination
import com.google.android.datatransport.runtime.TransportRuntime
import com.google.android.datatransport.runtime.time.Clock
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Same-package access exercises the resolved SDK registry, without reflection or a production hook. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [35], application = Application::class)
class MlKitTelemetryBoundaryTest {
    @Test fun bundledRecognizerStillConstructs_butCctCannotScheduleUploads() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clock = Clock { 0L }
        val registry = MetadataBackendRegistry(context, CreationContextFactory(context, clock, clock))
        // This fails before scheduling anything if a dependency re-introduces the upload backend.
        assertNull("ML Kit telemetry backend must not be registered", registry.get("cct"))
        MlKit.initialize(context)
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()).close()
        TransportRuntime.initialize(context)
        val transport = TransportRuntime.getInstance().newFactory(CCTDestination.INSTANCE)
            .getTransport("FIREBASE_ML_SDK", String::class.java, Encoding.of("json")) { it.toByteArray() }
        val completed = CompletableFuture<Exception?>()
        transport.schedule(Event.ofData("synthetic telemetry")) { completed.complete(it) }
        assertTrue(completed.get(5, TimeUnit.SECONDS) is IllegalArgumentException)
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        assertFalse(scheduler.allPendingJobs.any { it.service.className.startsWith("com.google.android.datatransport.") })
    }
}
