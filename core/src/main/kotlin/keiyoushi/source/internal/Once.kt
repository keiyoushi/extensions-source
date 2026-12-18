package keiyoushi.source.internal

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Runs [block] until it succeeds once; later and waiting calls get that result. */
internal fun <T> once(block: suspend () -> T): suspend () -> T {
    val lock = Mutex()
    var done = false
    var value: T? = null
    return {
        lock.withLock {
            if (!done) {
                value = block()
                done = true
            }
            @Suppress("UNCHECKED_CAST")
            value as T
        }
    }
}
