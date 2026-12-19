package eu.kanade.tachiyomi.extension.ja.pdftoshokan

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.DataOutputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

class VolumeFormatTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private fun volume(count: Int = 2, truncate: Boolean = false) = temporary.newFile().apply {
        DataOutputStream(FileOutputStream(this)).use { out ->
            out.write("CUSTOM_A".encodeToByteArray())
            out.write(ByteArray(8))
            out.writeInt(count)
            repeat(2) { page ->
                out.writeInt(100)
                out.writeInt(200)
                out.writeInt(4)
                if (!truncate || page == 0) out.write(byteArrayOf(1, 2, 3, 4))
            }
        }
    }

    @Test
    fun indexesPagesWithoutLoadingImages() {
        RandomAccessFile(volume(), "r").use { file ->
            val pages = VolumeFormat.index(file)
            assertEquals(listOf(32L, 48L), pages.map { it.offset })
            assertEquals(listOf(4, 4), pages.map { it.length })
        }
    }

    @Test
    fun rejectsTruncatedImages() {
        RandomAccessFile(volume(truncate = true), "r").use { file ->
            assertThrows(IOException::class.java) { VolumeFormat.index(file) }
        }
    }

    @Test
    fun rejectsUnboundedPageCounts() {
        RandomAccessFile(volume(count = Int.MAX_VALUE), "r").use { file ->
            assertThrows(IOException::class.java) { VolumeFormat.index(file) }
        }
    }

    @Test
    fun rejectsOtherFormatsWithSameFirstByte() {
        val file = volume()
        RandomAccessFile(file, "rw").use {
            it.write("CORRUPT!".encodeToByteArray())
            assertThrows(IOException::class.java) { VolumeFormat.index(it) }
        }
    }

    @Test
    fun streamedReadWaitsForTheRequestedPage() = runBlocking {
        RandomAccessFile(volume(), "r").use { file ->
            val requested = mutableListOf<Long>()
            val slice = VolumeFormat.streamedPage(file, 1) { bytes -> requested += bytes; true }!!
            assertEquals(48L, slice.offset)
            assertEquals(52L, requested.last())
        }
    }
}
