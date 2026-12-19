package eu.kanade.tachiyomi.extension.ja.pdftoshokan

import keiyoushi.utils.md5
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

class VolumeStoreTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private val address = "https://pdftoshokan.com/manga/44332/volume/1".toHttpUrl()

    private fun firstPage() = ByteArrayOutputStream().apply {
        DataOutputStream(this).apply {
            write("CUSTOM_A".encodeToByteArray())
            write(ByteArray(8))
            writeInt(2)
            writeInt(100)
            writeInt(200)
            writeInt(4)
            write(byteArrayOf(1, 2, 3, 4))
        }
    }.toByteArray()

    @Test
    fun readsFirstPageWhileRemainderIsStillDownloading() = runBlocking<Unit> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ready = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        try {
            val store = VolumeStore(temporary.newFolder())
            val volume = store.download(address, scope) { output ->
                output.write(firstPage())
                ready.complete(Unit)
                finish.await()
                DataOutputStream(output).apply {
                    writeInt(100)
                    writeInt(200)
                    writeInt(4)
                    write(byteArrayOf(5, 6, 7, 8))
                }
            }
            ready.await()
            assertEquals(2, volume.pageUrls().size)
            val page = store.page(address.newBuilder().fragment("0").build()) { false }!!
            page.image.use { assertArrayEquals(byteArrayOf(1, 2, 3, 4), it.readByteArray()) }
            finish.complete(Unit)
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
        }
    }

    @Test
    fun reportsEvictionEvenWhenIndexWasCached() {
        val dir = temporary.newFolder()
        val stored = File(dir, address.toString().md5().toHexString())
        val bytes = firstPage()
        bytes[19] = 1
        stored.writeBytes(bytes)
        val store = VolumeStore(dir)
        val url = address.newBuilder().fragment("0").build()
        store.page(url) { false }!!.image.close()
        stored.delete()
        assertThrows(FileNotFoundException::class.java) { store.page(url) { false } }
    }

    @Test
    fun stopsDownloadingUnsupportedFilesAtTheHeader() = runBlocking<Unit> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = VolumeStore(temporary.newFolder())
            val volume = store.download(address, scope) { output ->
                output.write("%PDF-1.7".encodeToByteArray() + ByteArray(12))
                throw AssertionError("Unsupported file download should already have stopped")
            }
            assertThrows(IOException::class.java) { runBlocking { volume.pageUrls() } }
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
        }
    }
}
