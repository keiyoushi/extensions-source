package keiyoushi.lib.rar

import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.util.zip.CRC32
import kotlin.experimental.inv
import kotlin.random.Random

class RarTest {

    // Larger than the segments the archive is split into, and than one scan
    private val files = List(40) { "book/page %03d.jpg".format(it) to Random(it).nextBytes(if (it == 7) 7_000_000 else 400_000 + it) }

    private val small = listOf("a.jpg" to ByteArray(10))

    @Test
    fun listsEveryFileOfARar4() = assertLists(rar4(files), prefixSize = 20)

    @Test
    fun listsEveryFileOfARar5() = assertLists(rar5(files), prefixSize = 16)

    @Test
    fun listsAnArchiveSmallerThanItsFirstRead() = assertLists(rar5(small), prefixSize = 16, small)

    @Test
    fun listsOnlyTheOuterFilesOfARarOfRars() {
        listOf(::rar4 to 20, ::rar5 to 16).forEach { (rar, prefixSize) ->
            val packed = List(3) { "issue $it.cbr" to rar(files, 0) }
            assertLists(rar(packed, 0), prefixSize, packed)
        }
    }

    @Test
    fun givesWhereAStoredFileIs() {
        val archive = rar4(files)
        val range = directoryOf(archive).entries[3].storedRange!!
        assertArrayEquals(files[3].second, archive.copyOfRange(range.first.toInt(), range.last.toInt() + 1))
    }

    @Test
    fun ignoresBytesAfterTheEnd() {
        assertEquals(files.size, directoryOf(rar4(files) + ByteArray(5000)).entries.size)
        assertEquals(files.size, directoryOf(rar5(files) + ByteArray(5000)).entries.size)
    }

    @Test
    fun readsTheUnicodeNameOfARar4AsItsPlainForm() {
        val archive = rar4(listOf("a.jpg\u0000\u0001x" to ByteArray(3)))
        assertEquals("a.jpg", directoryOf(archive).entries.single().name)
    }

    @Test
    fun rejectsSolidArchives() {
        assertThrows(UnsupportedOperationException::class.java) { directoryOf(rar4(files.take(1), flags = 0x8)) }
        assertThrows(UnsupportedOperationException::class.java) { directoryOf(rar5(files.take(1), flags = 0x4)) }
    }

    @Test
    fun rejectsIncompleteArchives() = listOf(rar4(files), rar5(files)).forEach { archive ->
        assertThrows(IOException::class.java) { directoryOf(archive.copyOf(archive.size * 3 / 5)) }
    }

    @Test
    fun rejectsDamagedHeaders() = listOf(rar4(files), rar5(files)).forEach { archive ->
        val header = directoryOf(archive).entries[20].dataRange.first.toInt()
        for (index in header..<header + 20) {
            val damaged = archive.copyOf().also { it[index] = it[index].inv() }
            assertThrows(IOException::class.java) { directoryOf(damaged) }
        }
    }

    @Test
    fun rejectsEncryptedHeaders() {
        assertThrows(UnsupportedOperationException::class.java) { directoryOf(rar4(files.take(1), flags = 0x80)) }
    }

    @Test
    fun rejectsOtherFiles() {
        assertThrows(UnsupportedOperationException::class.java) { directoryOf(ByteArray(100)) }
    }

    @Test
    fun readsAFileOfARar4() = assertReads(rar4(files))

    @Test
    fun readsAFileOfARar5() = assertReads(rar5(files))

    @Test
    fun rejectsCorruptData() {
        val archive = rar5(files)
        val directory = directoryOf(archive)
        val entry = archive.copyOfRange(directory.entries[3]).also { it[it.size - 1]++ }
        assertThrows(IOException::class.java) { readRarEntry(Buffer().write(entry), directory.prefix) }
    }

    private fun assertReads(archive: ByteArray) {
        val directory = directoryOf(archive)
        val entry = Buffer().write(archive.copyOfRange(directory.entries[3]))
        assertArrayEquals(files[3].second, readRarEntry(entry, directory.prefix).readByteArray())
    }

    private fun ByteArray.copyOfRange(entry: RarEntry) = copyOfRange(entry.dataRange.first.toInt(), entry.dataRange.last.toInt() + 1)

    private fun assertLists(archive: ByteArray, prefixSize: Int, files: List<Pair<String, ByteArray>> = this.files) {
        val directory = directoryOf(archive)
        assertArrayEquals(archive.copyOf(prefixSize), directory.prefix)
        assertEquals(prefixSize.toLong(), directory.entries.first().dataRange.first)
        directory.entries.zipWithNext { entry, next -> assertEquals(next.dataRange.first, entry.dataRange.last + 1) }
        assertEquals(files.map { it.first }, directory.entries.map { it.name })
    }

    private fun directoryOf(archive: ByteArray) = runBlocking {
        readRarDirectory(archive.size.toLong()) { Buffer().write(archive, it.first.toInt(), (it.last - it.first + 1).toInt()) }
    }

    private fun rar4(files: List<Pair<String, ByteArray>>, flags: Int = 0): ByteArray {
        fun block(type: Int, blockFlags: Int, fields: Buffer): Buffer {
            val body = Buffer().writeByte(type).writeShortLe(blockFlags).writeShortLe(7 + fields.size.toInt())
            body.writeAll(fields)
            return Buffer().writeShortLe(body.snapshot().toByteArray().crc32() and 0xffff).also { it.writeAll(body) }
        }
        val archive = Buffer().write("Rar!\u001a\u0007\u0000".encodeToByteArray())
        archive.writeAll(block(0x73, flags, Buffer().write(ByteArray(6))))
        files.forEach { (name, data) ->
            val fields = Buffer().writeIntLe(data.size).writeIntLe(data.size).writeByte(3).writeIntLe(data.crc32()).writeIntLe(0).writeByte(20).writeByte(0x30)
                .writeShortLe(name.length).writeIntLe(0).writeUtf8(name)
            archive.writeAll(block(0x74, 0x8000, fields))
            archive.write(data)
        }
        archive.writeAll(block(0x7b, 0x4000, Buffer()))
        return archive.readByteArray()
    }

    private fun rar5(files: List<Pair<String, ByteArray>>, flags: Int = 0): ByteArray {
        fun Buffer.writeVarInt(value: Int): Buffer = apply {
            var rest = value
            while (rest > 0x7f) {
                writeByte(rest and 0x7f or 0x80)
                rest = rest shr 7
            }
            writeByte(rest)
        }

        fun block(fields: Buffer): Buffer {
            val body = Buffer().writeVarInt(fields.size.toInt())
            body.writeAll(fields)
            return Buffer().writeIntLe(body.snapshot().toByteArray().crc32()).also { it.writeAll(body) }
        }
        val archive = Buffer().write("Rar!\u001a\u0007\u0001\u0000".encodeToByteArray())
        archive.writeAll(block(Buffer().writeVarInt(1).writeVarInt(0).writeVarInt(flags)))
        files.forEach { (name, data) ->
            val fields = Buffer().writeVarInt(2).writeVarInt(0x2).writeVarInt(data.size).writeVarInt(0x4).writeVarInt(data.size)
                .writeVarInt(0).writeIntLe(data.crc32()).writeVarInt(0).writeVarInt(0).writeVarInt(name.length).writeUtf8(name)
            archive.writeAll(block(fields))
            archive.write(data)
        }
        archive.writeAll(block(Buffer().writeVarInt(5).writeVarInt(0).writeVarInt(0)))
        return archive.readByteArray()
    }

    private fun ByteArray.crc32() = CRC32().also { it.update(this) }.value.toInt()
}
