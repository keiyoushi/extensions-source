package eu.kanade.tachiyomi.extension.id.holotoon

import kotlinx.coroutines.runBlocking
import okhttp3.Call
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

// Requests that hit a check together pass it once, and a failure is replayed for 10 s
internal class SiteCheck {
    @Volatile
    var timesPassed = 0
        private set

    private var failure: Failure? = null

    @Synchronized
    fun pass(call: Call, passedBefore: Int, solve: suspend () -> Unit) {
        if (timesPassed != passedBefore) return
        failure?.takeIf { Clock.System.now() - it.at < 10.seconds }?.let { throw it.error }

        try {
            runBlocking { solve() }
            timesPassed++
        } catch (e: Exception) {
            val error = e as? IOException ?: IOException(e.message, e)
            if (!call.isCanceled()) failure = Failure(Clock.System.now(), error)
            throw error
        }
    }

    private class Failure(val at: Instant, val error: IOException)
}
