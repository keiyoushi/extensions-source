package eu.kanade.tachiyomi.extension.en.ndli

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

// Requests rejected together share one verification attempt, whether it succeeds or fails
internal class VerificationGate(private val verify: suspend () -> Unit) {
    private val mutex = Mutex()

    @Volatile
    private var attempts = 0
    private var failure: Exception? = null

    suspend fun <T> execute(
        request: suspend () -> T,
        isRejected: (T) -> Boolean,
        discard: (T) -> Unit = {},
    ): T {
        val seen = attempts
        val first = request()
        if (!isRejected(first)) return first
        discard(first)

        mutex.withLock {
            if (attempts == seen) {
                try {
                    verify()
                    failure = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failure = e
                }
                attempts++
            }
            failure?.let { throw IOException("NDLI verification failed", it) }
        }

        // One retry only; the caller handles a second rejection
        return request()
    }
}
