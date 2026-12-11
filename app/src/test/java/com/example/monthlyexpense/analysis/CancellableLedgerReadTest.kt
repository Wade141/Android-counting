package com.example.monthlyexpense.analysis

import android.app.Application
import com.example.monthlyexpense.analysis.data.cancellableLedgerRead
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class CancellableLedgerReadTest {
    @Test fun cancellation_signalsBlockingReadAndReleasesItsTransaction() = runBlocking {
        AnalysisTestLedger().use { ledger ->
            val entered = CountDownLatch(1)
            val cancelled = CountDownLatch(1)
            val released = AtomicBoolean(false)
            val returned = AtomicBoolean(false)
            val read = launch(Dispatchers.IO) {
                try {
                    cancellableLedgerRead { signal, _ ->
                        ledger.helper.withAnalysisReadOnlyDatabase { db ->
                            assertTrue(db.inTransaction())
                            signal.setOnCancelListener { cancelled.countDown() }
                            entered.countDown()
                            check(cancelled.await(10, TimeUnit.SECONDS)) { "CancellationSignal did not reach the blocking read" }
                            signal.throwIfCanceled()
                        }
                    }
                    returned.set(true)
                } finally { released.set(true) }
            }
            try {
                assertTrue("Read never entered its transaction", entered.await(10, TimeUnit.SECONDS))
                read.cancelAndJoin()
                assertEquals(0L, cancelled.count)
                assertTrue(released.get())
                assertFalse(returned.get())
                // A subsequent writer can acquire the database after the cancelled read closes.
                ledger.add()
            } finally { read.cancelAndJoin() }
        }
    }
}
