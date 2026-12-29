package eu.kanade.tachiyomi.extension.en.ndli

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class VerificationGateTest {

    private var verified = false
    private var verifications = 0
    private var requests = 0

    private suspend fun VerificationGate.fetch(): Int = execute(
        request = {
            requests++
            if (verified) 200 else 401
        },
        isRejected = { it == 401 },
    )

    @Test
    fun `accepted request does not verify`() = runBlocking {
        verified = true
        assertEquals(200, VerificationGate { verifications++ }.fetch())
        assertEquals(0, verifications)
        assertEquals(1, requests)
    }

    @Test
    fun `rejected request verifies and retries`() = runBlocking {
        val gate = VerificationGate {
            verifications++
            verified = true
        }
        assertEquals(200, gate.fetch())
        assertEquals(1, verifications)
        assertEquals(2, requests)
    }

    @Test
    fun `second rejection is returned without looping`() = runBlocking {
        assertEquals(401, VerificationGate { verifications++ }.fetch())
        assertEquals(1, verifications)
        assertEquals(2, requests)
    }

    @Test
    fun `concurrent rejections verify once`() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val gate = VerificationGate {
            verifications++
            release.await()
            verified = true
        }
        val results = List(5) { async(start = CoroutineStart.UNDISPATCHED) { gate.fetch() } }
        release.complete(Unit)
        assertEquals(List(5) { 200 }, results.awaitAll())
        assertEquals(1, verifications)
    }

    @Test
    fun `concurrent rejections share one failure and a later request tries again`() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val gate = VerificationGate {
            verifications++
            release.await()
            throw IOException("redeem refused")
        }
        val results = List(5) {
            async(start = CoroutineStart.UNDISPATCHED) { runCatching { gate.fetch() } }
        }
        release.complete(Unit)
        assertTrue(results.awaitAll().all { it.exceptionOrNull() is IOException })
        assertEquals(1, verifications)

        assertTrue(runCatching { gate.fetch() }.isFailure)
        assertEquals(2, verifications)
    }
}
