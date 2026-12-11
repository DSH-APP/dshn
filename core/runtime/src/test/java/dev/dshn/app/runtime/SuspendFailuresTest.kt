package dev.dshn.app.runtime

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SuspendFailuresTest {
    @Test
    fun valuesPassThrough() = runBlocking {
        assertEquals(3, nullOnFailure { 3 })
        assertNull(nullOnFailure<Int> { null })
    }

    @Test
    fun ordinaryFailuresBecomeNull() = runBlocking {
        assertNull(nullOnFailure<Int> { error("Session bridge socket missing") })
        assertNull(nullOnFailure<Int> { throw IllegalArgumentException("INVALID_ATTACHMENT_REF") })
    }

    @Test
    fun innerTimeoutBecomesNullInsteadOfSilentCancellation() = runBlocking {
        // Same shape as RuntimeController.requireService(): withTimeout around waiting for the binder.
        val result = nullOnFailure<Int> { withTimeout(20) { delay(5_000); 1 } }
        assertNull(result)
        yield() // the calling coroutine is still active and keeps running
    }

    @Test
    fun cancellingTheCallerStillPropagates() = runBlocking {
        var resumedAfterCancel = false
        val job = launch {
            nullOnFailure<Int> { delay(10_000); 1 }
            resumedAfterCancel = true
            fail("nullOnFailure swallowed the caller's cancellation")
        }
        delay(50)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertTrue(!resumedAfterCancel)
    }
}
