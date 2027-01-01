package keiyoushi.lib.rar

import keiyoushi.utils.readUIntLittleEndian
import keiyoushi.utils.readUShortLittleEndian
import java.io.IOException
import java.util.zip.CRC32

/**
 * A header of an archive and the data after it, [size] bytes together.
 *
 * @property name the file's path, null when it isn't one
 * @property isStored whether the file's data is uncompressed
 * @property isEnd whether the archive ends here
 */
internal class RarBlock(
    val name: String?,
    val headerSize: Int,
    val size: Long,
    val isStored: Boolean,
    val isEnd: Boolean,
)

/** Enough bytes for any file header: its fields and a name. */
internal const val MAX_HEADER_SIZE = 1024

private val SIGNATURE = "Rar!\u001a\u0007".encodeToByteArray()

/** Whether these bytes, the first of a file, are those of a RAR. */
fun ByteArray.isRar() = size >= SIGNATURE.size && SIGNATURE.indices.all { this[it] == SIGNATURE[it] }

/** The headers of a RAR version. */
internal sealed class RarFormat {

    /** Where the archive's own header ends, from its first bytes. */
    fun archiveHeaderEnd(head: ByteArray): Int {
        if (isEncrypted(head)) throw UnsupportedOperationException("Encrypted RAR archives aren't supported")
        if (isSolid(head)) throw UnsupportedOperationException("Solid RAR archives aren't supported")
        val header = block(head.copyOfRange(signatureSize, signatureSize + MAX_HEADER_SIZE))
        return signatureSize + (header ?: throw IOException("Corrupt RAR archive")).headerSize
    }

    protected abstract val signatureSize: Int

    /** Whether the archive's headers are encrypted. */
    protected abstract fun isEncrypted(head: ByteArray): Boolean

    /** Whether the archive's files are compressed as one. */
    protected abstract fun isSolid(head: ByteArray): Boolean

    /** The block whose header [bytes], [MAX_HEADER_SIZE] of them, start with, or null if it's damaged. */
    abstract fun block(bytes: ByteArray): RarBlock?

    /** Whether a file's header is at [index], going by its checksum. */
    abstract fun isFileHeader(bytes: ByteArray, index: Int): Boolean

    companion object {
        fun of(head: ByteArray): RarFormat {
            if (!head.isRar()) throw UnsupportedOperationException("Not a RAR archive")
            return if (head[SIGNATURE.size].toInt() == 0) Rar4 else Rar5
        }
    }
}

private object Rar4 : RarFormat() {
    override val signatureSize = 7

    // Offsets in a header
    private const val TYPE = 2
    private const val FLAGS = 3
    private const val HEADER_SIZE = 5
    private const val DATA_SIZE = 7

    // Offsets in a file's header
    private const val METHOD = 25
    private const val NAME_SIZE = 26
    private const val FILE_FIELDS_END = 32
    private const val DATA_SIZE_HIGH = 32
    private const val LARGE_FILE_FIELDS_END = 40

    private const val TYPE_FILE = 0x74
    private const val TYPE_END = 0x7b
    private val TYPES = 0x72..TYPE_END
    private const val ARCHIVE_FLAG_SOLID = 0x8
    private const val ARCHIVE_FLAG_ENCRYPTED = 0x80
    private const val FILE_FLAG_LARGE = 0x100
    private const val FLAG_HAS_DATA = 0x8000
    private const val METHOD_STORED = 0x30
    private val METHODS = METHOD_STORED..0x35

    override fun isEncrypted(head: ByteArray) = head.readUShortLittleEndian(signatureSize + FLAGS) and ARCHIVE_FLAG_ENCRYPTED != 0

    override fun isSolid(head: ByteArray) = head.readUShortLittleEndian(signatureSize + FLAGS) and ARCHIVE_FLAG_SOLID != 0

    override fun block(bytes: ByteArray): RarBlock? {
        val headerSize = bytes.readUShortLittleEndian(HEADER_SIZE)
        val type = bytes[TYPE].toInt()
        if (headerSize < DATA_SIZE || type !in TYPES) return null
        if (type == TYPE_FILE && headerSize <= bytes.size && !isFileHeader(bytes, 0)) return null
        val flags = bytes.readUShortLittleEndian(FLAGS)
        val isLarge = type == TYPE_FILE && flags and FILE_FLAG_LARGE != 0
        var size = headerSize.toLong()
        if (flags and FLAG_HAS_DATA != 0) size += bytes.readUIntLittleEndian(DATA_SIZE)
        if (isLarge) size += bytes.readUIntLittleEndian(DATA_SIZE_HIGH) shl 32
        return RarBlock(
            name = if (type == TYPE_FILE) bytes.name(if (isLarge) LARGE_FILE_FIELDS_END else FILE_FIELDS_END) else null,
            headerSize = headerSize,
            size = size,
            isStored = bytes[METHOD].toInt() == METHOD_STORED,
            isEnd = type == TYPE_END,
        )
    }

    // A Unicode name follows its plain form and a zero byte
    private fun ByteArray.name(start: Int) = decodeToString(start, minOf(size, start + readUShortLittleEndian(NAME_SIZE))).substringBefore('\u0000')

    override fun isFileHeader(bytes: ByteArray, index: Int): Boolean {
        if (index + FILE_FIELDS_END > bytes.size || bytes[index + TYPE].toInt() != TYPE_FILE) return false
        // The checksum is 16 bits, which compressed data matches by chance in a big file
        val size = bytes.readUShortLittleEndian(index + HEADER_SIZE)
        val fieldsFit = bytes.readUShortLittleEndian(index + FLAGS) and FLAG_HAS_DATA != 0 &&
            bytes[index + METHOD] in METHODS &&
            FILE_FIELDS_END + bytes.readUShortLittleEndian(index + NAME_SIZE) <= size
        if (!fieldsFit || size > MAX_HEADER_SIZE || index + size > bytes.size) return false
        return bytes.crc32(index + TYPE, index + size) and 0xffff == bytes.readUShortLittleEndian(index).toLong()
    }
}

private object Rar5 : RarFormat() {
    override val signatureSize = 8

    // The header's size follows its checksum
    private const val HEADER_SIZE = 4
    private const val MIN_FILE_HEADER_SIZE = 32

    private const val TYPE_FILE = 2
    private const val TYPE_ENCRYPTION = 4
    private const val TYPE_END = 5
    private const val FLAG_EXTRA = 0x1
    private const val FLAG_DATA = 0x2
    private const val ARCHIVE_FLAG_SOLID = 0x4
    private const val FILE_FLAG_TIME = 0x2
    private const val FILE_FLAG_CRC = 0x4
    private const val COMPRESSION_METHOD = 0x380

    override fun isEncrypted(head: ByteArray): Boolean {
        val reader = VarIntReader(head, signatureSize + HEADER_SIZE)
        reader.next() // header size
        return reader.next().toInt() == TYPE_ENCRYPTION
    }

    override fun isSolid(head: ByteArray): Boolean {
        val reader = VarIntReader(head, signatureSize + HEADER_SIZE)
        reader.next() // header size
        reader.next() // type
        if (reader.next().toInt() and FLAG_EXTRA != 0) reader.next() // extra area size
        return reader.next().toInt() and ARCHIVE_FLAG_SOLID != 0
    }

    override fun block(bytes: ByteArray): RarBlock? {
        val reader = VarIntReader(bytes, HEADER_SIZE)
        val fieldsSize = reader.next()
        if (fieldsSize !in 1..MAX_ANY_HEADER_SIZE) return null
        val headerSize = reader.position + fieldsSize.toInt()
        if (headerSize <= bytes.size && bytes.crc32(HEADER_SIZE, headerSize) != bytes.readUIntLittleEndian(0)) return null
        val type = reader.next().toInt()
        val flags = reader.next().toInt()
        if (flags and FLAG_EXTRA != 0) reader.next() // extra area size
        val dataSize = if (flags and FLAG_DATA != 0) reader.next() else 0
        if (dataSize < 0) return null
        var name: String? = null
        var isStored = false
        if (type == TYPE_FILE) {
            val fileFlags = reader.next().toInt()
            reader.next() // unpacked size
            reader.next() // attributes
            if (fileFlags and FILE_FLAG_TIME != 0) reader.position += 4
            if (fileFlags and FILE_FLAG_CRC != 0) reader.position += 4
            isStored = reader.next().toInt() and COMPRESSION_METHOD == 0
            reader.next() // host OS
            val nameSize = reader.next().coerceIn(0, MAX_HEADER_SIZE.toLong()).toInt()
            name = bytes.decodeToString(reader.position, minOf(bytes.size, reader.position + nameSize))
        }
        return RarBlock(name, headerSize, headerSize + dataSize, isStored, isEnd = type == TYPE_END)
    }

    override fun isFileHeader(bytes: ByteArray, index: Int): Boolean {
        if (index + MIN_FILE_HEADER_SIZE > bytes.size) return false
        val reader = VarIntReader(bytes, index + HEADER_SIZE)
        val size = reader.next()
        if (size !in 1..MAX_HEADER_SIZE) return false
        val end = reader.position + size.toInt()
        if (reader.next().toInt() != TYPE_FILE || end > bytes.size) return false
        return bytes.crc32(index + HEADER_SIZE, end) == bytes.readUIntLittleEndian(index)
    }

    // The format's own limit
    private const val MAX_ANY_HEADER_SIZE = 2 * 1024 * 1024L
}

/** Reads RAR 5's numbers: 7 bits to a byte, the lowest first, with the top bit set on all but the last. */
private class VarIntReader(private val bytes: ByteArray, var position: Int) {
    fun next(): Long {
        var value = 0L
        for (shift in 0..56 step 7) {
            val byte = bytes[position++].toInt()
            value = value or ((byte and 0x7f).toLong() shl shift)
            if (byte and 0x80 == 0) break
        }
        return value
    }
}

private fun ByteArray.crc32(start: Int, end: Int) = CRC32().also { it.update(this, start, end - start) }.value
