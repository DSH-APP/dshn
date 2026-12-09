package dev.dshn.app.runtime

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Runs [block] and returns null on any failure, including an inner `withTimeout` that expired
 * (`TimeoutCancellationException` is a `CancellationException`, e.g. `RuntimeController.requireService()`
 * giving up after 10 s), while a real cancellation of the calling coroutine still propagates.
 */
internal suspend fun <T> nullOnFailure(block: suspend () -> T?): T? = try {
    block()
} catch (e: CancellationException) {
    currentCoroutineContext().ensureActive()
    null
} catch (_: Throwable) {
    null
}
