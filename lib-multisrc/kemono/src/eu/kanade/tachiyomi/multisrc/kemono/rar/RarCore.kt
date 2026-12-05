package eu.kanade.tachiyomi.multisrc.kemono.rar

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class RarBitReader(
    private var input: InputStream,
    bufferSize: Int = 8192,
) {
    private val byteBuf = ByteArray(bufferSize)
    private var bytePos = 0
    private var byteLimit = 0

    private var bitBuf: Long = 0L
    private var bitsLeft: Int = 0
    private var eofReached = false

    var totalBitsRead: Long = 0L
        private set

    fun reset(newInput: InputStream) {
        input = newInput
        bytePos = 0
        byteLimit = 0
        bitBuf = 0L
        bitsLeft = 0
        eofReached = false
        totalBitsRead = 0L
    }

    private fun readNextByteRaw(): Int {
        if (bytePos >= byteLimit) {
            if (eofReached) return -1
            bytePos = 0
            byteLimit = input.read(byteBuf, 0, byteBuf.size)
            if (byteLimit <= 0) {
                byteLimit = 0
                eofReached = true
                return -1
            }
        }
        return byteBuf[bytePos++].toInt() and 0xFF
    }

    private fun fillBits(minBits: Int) {
        while (bitsLeft < minBits) {
            val next = readNextByteRaw()
            if (next < 0) break
            bitBuf = (bitBuf shl 8) or next.toLong()
            bitsLeft += 8
        }
    }

    fun readBits(n: Int): Int {
        if (n == 0) return 0
        require(n in 1..32) { "Bit count out of range: $n" }
        fillBits(n)
        if (bitsLeft < n) {
            throw EOFException("Unexpected EOF while reading $n bits (only $bitsLeft available)")
        }
        val shift = bitsLeft - n
        val mask = if (n == 32) 0xFFFFFFFFL else (1L shl n) - 1L
        val value = ((bitBuf ushr shift) and mask).toInt()
        bitsLeft -= n
        bitBuf = if (bitsLeft == 0) 0L else bitBuf and ((1L shl bitsLeft) - 1L)
        totalBitsRead += n
        return value
    }

    fun peek16Padded(n: Int = 15): Int {
        require(n in 1..16) { "Peek count out of range: $n" }
        fillBits(n)
        val avail = minOf(bitsLeft, n)
        if (avail == 0) return 0
        val raw = ((bitBuf ushr (bitsLeft - avail)) and ((1L shl avail) - 1L)).toInt()
        val leftAligned16 = raw shl (16 - avail)
        return (avail shl 16) or leftAligned16
    }

    fun consumeBits(n: Int) {
        if (n == 0) return
        require(n in 1..bitsLeft) { "Cannot consume $n bits (only $bitsLeft buffered)" }
        bitsLeft -= n
        bitBuf = if (bitsLeft == 0) 0L else bitBuf and ((1L shl bitsLeft) - 1L)
        totalBitsRead += n
    }

    fun alignByte() {
        val rem = bitsLeft and 7
        if (rem > 0) {
            consumeBits(rem)
        }
    }
}

class RarHuffmanDecoder {
    companion object {
        const val MAX_CODE_LENGTH = 15
        private const val MAX_QUICK_BITS = 10
        private const val MAX_QUICK_SIZE = 1 shl MAX_QUICK_BITS
    }

    private val limit = IntArray(MAX_CODE_LENGTH + 1)
    private val pos = IntArray(MAX_CODE_LENGTH + 1)
    private var symbol = IntArray(0)
    private var minLen = 0
    private var quickBits = 0
    private val quickLen = IntArray(MAX_QUICK_SIZE)
    private val quickSym = IntArray(MAX_QUICK_SIZE)
    private val counts = IntArray(MAX_CODE_LENGTH + 1)
    private val writeOffsets = IntArray(MAX_CODE_LENGTH + 1)

    fun init(lengths: IntArray, offset: Int = 0, count: Int = lengths.size - offset) {
        require(offset >= 0 && count >= 0 && offset + count <= lengths.size) {
            "Invalid Huffman slice: offset=$offset, count=$count, size=${lengths.size}"
        }
        limit.fill(0)
        pos.fill(0)
        quickLen.fill(0)
        quickSym.fill(0)
        counts.fill(0)

        var totalSymbols = 0
        for (i in 0 until count) {
            val len = lengths[offset + i]
            require(len in 0..MAX_CODE_LENGTH) { "Invalid Huffman code length: $len" }
            if (len > 0) {
                counts[len]++
                totalSymbols++
            }
        }

        if (totalSymbols == 0) {
            symbol = IntArray(0)
            minLen = 0
            quickBits = 0
            return
        }

        if (symbol.size < totalSymbols) {
            symbol = IntArray(totalSymbols)
        }

        var firstNonZero = 1
        while (firstNonZero <= MAX_CODE_LENGTH && counts[firstNonZero] == 0) {
            firstNonZero++
        }
        minLen = firstNonZero

        var lastNonZero = MAX_CODE_LENGTH
        while (lastNonZero >= 1 && counts[lastNonZero] == 0) {
            lastNonZero--
        }
        quickBits = minOf(lastNonZero, MAX_QUICK_BITS)

        var code = 0
        var symOffset = 0
        for (len in 1..MAX_CODE_LENGTH) {
            code = code shl 1
            pos[len] = symOffset
            val c = counts[len]
            if (c > 0) {
                val maxAllowed = 1 shl len
                require(code + c <= maxAllowed) {
                    "Over-subscribed canonical Huffman tree at length $len (code=$code, count=$c, max=$maxAllowed)"
                }
                code += c
                symOffset += c
            }
            limit[len] = code shl (16 - len)
        }

        System.arraycopy(pos, 0, writeOffsets, 0, MAX_CODE_LENGTH + 1)
        for (sym in 0 until count) {
            val len = lengths[offset + sym]
            if (len > 0) {
                symbol[writeOffsets[len]++] = sym
            }
        }

        if (quickBits > 0) {
            for (len in minLen..quickBits) {
                val startIdx = pos[len]
                val endIdx = startIdx + counts[len]
                val baseCode = if (len == 1) 0 else (limit[len - 1] ushr (16 - len))
                val shift = quickBits - len
                for (i in startIdx until endIdx) {
                    val c = baseCode + (i - startIdx)
                    val sym = symbol[i]
                    val qStart = c shl shift
                    val qEnd = (c + 1) shl shift
                    for (q in qStart until qEnd) {
                        quickLen[q] = len
                        quickSym[q] = sym
                    }
                }
            }
        }
    }

    fun readSym(br: RarBitReader): Int {
        require(minLen > 0) { "Attempted to decode symbol from an empty Huffman table" }

        val packed = br.peek16Padded(MAX_CODE_LENGTH)
        val availBits = packed ushr 16
        val v = packed and 0xFFFF
        if (availBits == 0) {
            throw EOFException("Unexpected EOF while decoding Huffman symbol")
        }

        if (quickBits > 0 && v < limit[quickBits]) {
            val qIdx = v ushr (16 - quickBits)
            val len = quickLen[qIdx]
            if (len > availBits) {
                throw EOFException("Unexpected EOF mid-Huffman code (needed $len bits, got $availBits)")
            }
            br.consumeBits(len)
            return quickSym[qIdx]
        }

        val startBits = maxOf(minLen, quickBits + 1)
        for (bits in startBits..MAX_CODE_LENGTH) {
            if (v < limit[bits]) {
                if (bits > availBits) {
                    throw EOFException("Unexpected EOF mid-Huffman code (needed $bits bits, got $availBits)")
                }
                val idx = pos[bits] + ((v - limit[bits - 1]) ushr (16 - bits))
                br.consumeBits(bits)
                return symbol[idx]
            }
        }

        throw IllegalStateException("Invalid Huffman bitstream code (v=0x${v.toString(16)})")
    }
}

private const val HUFFMAN_BC = 20

internal fun RarBitReader.readHuffmanCodeLengths(
    totalCodes: Int,
    bitLengthTable: RarHuffmanDecoder,
    oldLengths: IntArray? = null,
    dstLengths: IntArray = IntArray(totalCodes),
): IntArray {
    val bitLengths = IntArray(HUFFMAN_BC)
    var i = 0
    while (i < HUFFMAN_BC) {
        val len = readBits(4)
        if (len == 15) {
            val zeroCount = readBits(4)
            if (zeroCount == 0) {
                bitLengths[i++] = 15
            } else {
                val end = minOf(HUFFMAN_BC, i + zeroCount + 2)
                while (i < end) {
                    bitLengths[i++] = 0
                }
            }
        } else {
            bitLengths[i++] = len
        }
    }
    bitLengthTable.init(bitLengths)

    var idx = 0
    while (idx < totalCodes) {
        val sym = bitLengthTable.readSym(this)
        when {
            sym < 16 -> {
                dstLengths[idx] = if (oldLengths != null) (sym + oldLengths[idx]) and 15 else sym
                idx++
            }
            sym == 16 -> {
                require(idx > 0) { "Huffman repeat-previous code (16) at index 0" }
                val repeat = readBits(3) + 3
                val prev = dstLengths[idx - 1]
                val end = minOf(totalCodes, idx + repeat)
                while (idx < end) {
                    dstLengths[idx++] = prev
                }
            }
            sym == 17 -> {
                require(idx > 0) { "Huffman repeat-previous code (17) at index 0" }
                val repeat = readBits(7) + 11
                val prev = dstLengths[idx - 1]
                val end = minOf(totalCodes, idx + repeat)
                while (idx < end) {
                    dstLengths[idx++] = prev
                }
            }
            sym == 18 -> {
                val repeat = readBits(3) + 3
                val end = minOf(totalCodes, idx + repeat)
                while (idx < end) {
                    dstLengths[idx++] = 0
                }
            }
            sym == 19 -> {
                val repeat = readBits(7) + 11
                val end = minOf(totalCodes, idx + repeat)
                while (idx < end) {
                    dstLengths[idx++] = 0
                }
            }
            else -> throw IllegalStateException("Invalid Huffman bit-length symbol: $sym")
        }
    }

    return dstLengths
}

fun interface RarBlockFilter {
    fun apply(window: ByteArray, windowMask: Int, blockStart: Long, length: Int, fileOffset: Long): ByteArray?
}

data class PendingFilter(
    val startPos: Long,
    val length: Int,
    val filter: RarBlockFilter,
)

class RarDecodeWindow(
    requestedDictSize: Int,
    maxDictionarySize: Long = 256L * 1024L * 1024L,
) {
    var size: Int
        private set
    private var mask: Int
    private var buf: ByteArray

    var writePos: Long = 0L
        private set
    var readPos: Long = 0L
        private set

    private val filters = ArrayDeque<PendingFilter>()

    init {
        require(requestedDictSize > 0) { "Dictionary size must be positive: $requestedDictSize" }
        var pow2 = 1L
        while (pow2 < requestedDictSize.toLong()) {
            pow2 = pow2 shl 1
        }
        // Must be at least twice the largest filter block, as in unrar's Unpack::Init.
        pow2 = maxOf(pow2, 0x40000L)
        require(pow2 <= maxDictionarySize && pow2 <= Int.MAX_VALUE.toLong()) {
            "Requested RAR dictionary size ($pow2 bytes) exceeds maxDictionarySize ($maxDictionarySize bytes)"
        }
        size = pow2.toInt()
        mask = size - 1
        buf = ByteArray(size)
    }

    fun resetForNewFile(keepHistory: Boolean) {
        filters.clear()
        if (!keepHistory) {
            buf.fill(0)
            writePos = 0L
            readPos = 0L
        } else {
            readPos = writePos
        }
    }

    fun availableToFlush(): Long = writePos - readPos

    fun ensureSize(requestedDictSize: Int, maxDictionarySize: Long = 256L * 1024L * 1024L) {
        if (requestedDictSize <= size) return
        var pow2 = size.toLong()
        while (pow2 < requestedDictSize.toLong()) pow2 = pow2 shl 1
        require(pow2 <= maxDictionarySize && pow2 <= Int.MAX_VALUE.toLong()) {
            "Requested RAR dictionary size ($pow2 bytes) exceeds maxDictionarySize ($maxDictionarySize bytes)"
        }
        val newSize = pow2.toInt()
        val newMask = newSize - 1
        val newBuf = ByteArray(newSize)
        val historyLen = minOf(writePos, size.toLong()).toInt()
        for (i in 0 until historyLen) {
            val pos = writePos - historyLen + i
            newBuf[(pos and newMask.toLong()).toInt()] = buf[(pos and mask.toLong()).toInt()]
        }
        size = newSize
        mask = newMask
        buf = newBuf
    }

    fun readByteAt(pos: Long): Int = buf[(pos and mask.toLong()).toInt()].toInt() and 0xFF

    fun writeByte(b: Int) {
        buf[(writePos and mask.toLong()).toInt()] = b.toByte()
        writePos++
    }

    fun writeBytes(src: ByteArray, off: Int, len: Int) {
        if (len == 0) return
        var srcOff = off
        var rem = len
        while (rem > 0) {
            val dstIdx = (writePos and mask.toLong()).toInt()
            val chunk = minOf(rem, size - dstIdx)
            System.arraycopy(src, srcOff, buf, dstIdx, chunk)
            srcOff += chunk
            writePos += chunk
            rem -= chunk
        }
    }

    fun copyBytes(distance: Int, length: Int) {
        require(distance in 1..size) { "Invalid LZ match distance: $distance (window size=$size)" }
        if (length <= 0) return

        if (distance >= length) {
            var srcPos = writePos - distance.toLong()
            var rem = length
            while (rem > 0) {
                val srcIdx = (srcPos and mask.toLong()).toInt()
                val dstIdx = (writePos and mask.toLong()).toInt()
                val chunk = minOf(rem, minOf(size - srcIdx, size - dstIdx))
                System.arraycopy(buf, srcIdx, buf, dstIdx, chunk)
                srcPos += chunk
                writePos += chunk
                rem -= chunk
            }
        } else {
            var srcPos = writePos - distance.toLong()
            repeat(length) {
                val b = buf[(srcPos and mask.toLong()).toInt()]
                buf[(writePos and mask.toLong()).toInt()] = b
                srcPos++
                writePos++
            }
        }
    }

    fun addFilter(startPos: Long, length: Int, filter: RarBlockFilter) {
        require(startPos >= readPos) { "Filter startPos ($startPos) is behind readPos ($readPos)" }
        filters.addLast(PendingFilter(startPos, length, filter))
    }

    fun flushTo(out: OutputStream, fileBasePos: Long = 0L, maxBytes: Long = Long.MAX_VALUE): Long {
        if (maxBytes <= 0L) return 0L
        var totalFlushed = 0L

        while (readPos < writePos && totalFlushed < maxBytes) {
            val remainingCap = maxBytes - totalFlushed
            val nextFilter = filters.firstOrNull()
            if (nextFilter == null) {
                val toWrite = minOf(writePos - readPos, remainingCap).toInt()
                totalFlushed += writeWindowSlice(out, readPos, toWrite)
                break
            }

            if (nextFilter.startPos < readPos) {
                filters.removeFirst()
                continue
            }

            if (readPos < nextFilter.startPos) {
                val plainLen = minOf(nextFilter.startPos - readPos, writePos - readPos, remainingCap).toInt()
                totalFlushed += writeWindowSlice(out, readPos, plainLen)
                continue
            }

            val filterEnd = nextFilter.startPos + nextFilter.length.toLong()
            if (writePos < filterEnd) {
                break
            }

            filters.removeFirst()
            val transformed = nextFilter.filter.apply(
                window = buf,
                windowMask = mask,
                blockStart = nextFilter.startPos,
                length = nextFilter.length,
                fileOffset = nextFilter.startPos - fileBasePos,
            )

            if (transformed != null) {
                val toWrite = minOf(transformed.size.toLong(), remainingCap).toInt()
                if (toWrite > 0) {
                    out.write(transformed, 0, toWrite)
                    totalFlushed += toWrite
                }
            } else {
                val toWrite = minOf(nextFilter.length.toLong(), remainingCap).toInt()
                if (toWrite > 0) {
                    totalFlushed += writeWindowSlice(out, nextFilter.startPos, toWrite)
                }
            }
            readPos = filterEnd
        }

        return totalFlushed
    }

    private fun writeWindowSlice(out: OutputStream, start: Long, length: Int): Long {
        var cur = start
        var rem = length
        while (rem > 0) {
            val idx = (cur and mask.toLong()).toInt()
            val chunk = minOf(rem, size - idx)
            out.write(buf, idx, chunk)
            cur += chunk
            rem -= chunk
        }
        readPos = start + length.toLong()
        return length.toLong()
    }
}

internal fun extractWindowBlock(window: ByteArray, windowMask: Int, blockStart: Long, length: Int): ByteArray {
    val data = ByteArray(length)
    var srcPos = blockStart
    var dstOff = 0
    var rem = length
    while (rem > 0) {
        val srcIdx = (srcPos and windowMask.toLong()).toInt()
        val chunk = minOf(rem, window.size - srcIdx)
        System.arraycopy(window, srcIdx, data, dstOff, chunk)
        srcPos += chunk
        dstOff += chunk
        rem -= chunk
    }
    return data
}

internal inline fun InputStream.copyRarStoredStream(
    packedSize: Long,
    unpackedSize: Long,
    isEncrypted: Boolean,
    formatLabel: String,
    onChunk: (buf: ByteArray, off: Int, len: Int) -> Unit,
): Long {
    val validStoredSize = if (isEncrypted) {
        packedSize == 0L || packedSize == ((unpackedSize + 15L) and -16L)
    } else {
        packedSize == unpackedSize
    }
    require(validStoredSize) {
        "Corrupt stored $formatLabel entry: packedSize ($packedSize) incompatible with unpackedSize ($unpackedSize, encrypted=$isEncrypted)"
    }
    if (unpackedSize == 0L) return 0L

    val copyBuf = ByteArray(65536)
    var remaining = unpackedSize
    var totalCopied = 0L
    while (remaining > 0L) {
        val toRead = minOf(remaining, copyBuf.size.toLong()).toInt()
        var off = 0
        while (off < toRead) {
            val n = read(copyBuf, off, toRead - off)
            if (n <= 0) {
                throw EOFException("Unexpected EOF in stored $formatLabel entry (missing ${remaining - off} bytes)")
            }
            off += n
        }
        onChunk(copyBuf, 0, toRead)
        totalCopied += toRead
        remaining -= toRead
    }
    return totalCopied
}

internal interface RarStreamDecoder {
    fun ensureWindowSize(requestedDictSize: Int, maxDictionarySize: Long = 256L * 1024L * 1024L)
    fun decodeEntryStream(
        packedInput: InputStream,
        packedSize: Long,
        unpackedSize: Long,
        method: Int,
        isSolid: Boolean,
        isEncrypted: Boolean,
        out: OutputStream,
        extraDist: Boolean = false,
    ): Long
}

@Serializable
enum class RarFormat {
    RAR5,
    RAR4,
    RAR20,
    RAR15,
}

@Serializable
sealed class RarEncryptionSpec {
    @Serializable
    @SerialName("r4")
    data class Rar4Aes128(
        val salt: ByteArray,
    ) : RarEncryptionSpec() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as Rar4Aes128
            return salt.contentEquals(other.salt)
        }

        override fun hashCode(): Int = salt.contentHashCode()
    }

    @Serializable
    @SerialName("r5")
    data class Rar5Aes256(
        val kdfCount: Int,
        val salt: ByteArray,
        val iv: ByteArray,
        val useHmac: Boolean,
        val pswCheck: ByteArray?,
        val pswCheckCsum: ByteArray?,
    ) : RarEncryptionSpec() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false

            other as Rar5Aes256

            if (kdfCount != other.kdfCount) return false
            if (!salt.contentEquals(other.salt)) return false
            if (!iv.contentEquals(other.iv)) return false
            if (useHmac != other.useHmac) return false
            if (pswCheck != null) {
                if (other.pswCheck == null) return false
                if (!pswCheck.contentEquals(other.pswCheck)) return false
            } else if (other.pswCheck != null) {
                return false
            }
            if (pswCheckCsum != null) {
                if (other.pswCheckCsum == null) return false
                if (!pswCheckCsum.contentEquals(other.pswCheckCsum)) return false
            } else if (other.pswCheckCsum != null) {
                return false
            }

            return true
        }

        override fun hashCode(): Int {
            var result = kdfCount
            result = 31 * result + salt.contentHashCode()
            result = 31 * result + iv.contentHashCode()
            result = 31 * result + useHmac.hashCode()
            result = 31 * result + (pswCheck?.contentHashCode() ?: 0)
            result = 31 * result + (pswCheckCsum?.contentHashCode() ?: 0)
            return result
        }
    }

    @Serializable
    @SerialName("lc")
    data class LegacyCipher(
        val unpackVersion: Int,
    ) : RarEncryptionSpec()
}

data class RarEntry(
    val format: RarFormat,
    val filename: String,
    val headerPos: Long,
    val payloadPos: Long,
    val packedSize: Long,
    val fetchStartPos: Long,
    val totalSize: Long,
    val unpackSize: Long,
    val unpackVersion: Int,
    val method: Int,
    val dictSize: Int,
    val dataCrc32: Int?,
    val isDir: Boolean,
    val isSolid: Boolean,
    val solidGroup: Int,
    val encryption: RarEncryptionSpec?,
    val isRedir: Boolean = false,
) {
    val endPosInclusive: Long get() = headerPos + totalSize - 1L
}

data class RarIndex(
    val format: RarFormat,
    val isSolid: Boolean,
    val entries: List<RarEntry>,
)

data class Rar5DerivedKeys(
    val aesKey: ByteArray,
    val hmacKey: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as Rar5DerivedKeys

        if (!aesKey.contentEquals(other.aesKey)) return false
        if (!hmacKey.contentEquals(other.hmacKey)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = aesKey.contentHashCode()
        result = 31 * result + hmacKey.contentHashCode()
        return result
    }
}

object RarCrypto {
    private const val MAX_RAR5_KDF_COUNT = 24

    fun deriveAndVerifyRar5Keys(password: String, spec: RarEncryptionSpec.Rar5Aes256): Rar5DerivedKeys {
        require(spec.kdfCount in 0..MAX_RAR5_KDF_COUNT) {
            "RAR5 KDF iteration exponent (${spec.kdfCount}) exceeds safety limit ($MAX_RAR5_KDF_COUNT)"
        }
        require(spec.salt.size == 16 && spec.iv.size == 16) { "Invalid RAR5 salt/IV length" }

        val pwBytes = password.toByteArray(Charsets.UTF_8)
        val mac = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(pwBytes, "HmacSHA256"))
        }

        val saltBlock = ByteArray(spec.salt.size + 4)
        System.arraycopy(spec.salt, 0, saltBlock, 0, spec.salt.size)
        saltBlock[spec.salt.size + 3] = 1

        var u = mac.doFinal(saltBlock)
        val t = u.copyOf()

        val iterations = 1 shl spec.kdfCount
        repeat(iterations - 1) {
            u = mac.doFinal(u)
            for (j in 0 until 32) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
        }
        val aesKey = t.copyOf()

        repeat(16) {
            u = mac.doFinal(u)
            for (j in 0 until 32) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
        }
        val hmacKey = t.copyOf()

        repeat(16) {
            u = mac.doFinal(u)
            for (j in 0 until 32) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
        }

        if (spec.pswCheck != null) {
            if (spec.pswCheckCsum != null && spec.pswCheckCsum.size == 4) {
                val digest = MessageDigest.getInstance("SHA-256").digest(spec.pswCheck)
                val validHeaderCheck = digest[0] == spec.pswCheckCsum[0] &&
                    digest[1] == spec.pswCheckCsum[1] &&
                    digest[2] == spec.pswCheckCsum[2] &&
                    digest[3] == spec.pswCheckCsum[3]
                require(validHeaderCheck) { "Corrupt RAR5 password check checksum in file header" }
            }

            val calcCheck = ByteArray(8) { i ->
                (t[i].toInt() xor t[i + 8].toInt() xor t[i + 16].toInt() xor t[i + 24].toInt()).toByte()
            }
            require(calcCheck.contentEquals(spec.pswCheck)) {
                "Incorrect password for RAR5 encrypted entry"
            }
        }

        return Rar5DerivedKeys(aesKey = aesKey, hmacKey = hmacKey)
    }

    fun computeRar5HmacCrc32(hmacKey: ByteArray, plainCrc32: Int): Int {
        val crcBytes = byteArrayOf(
            (plainCrc32 and 0xFF).toByte(),
            ((plainCrc32 ushr 8) and 0xFF).toByte(),
            ((plainCrc32 ushr 16) and 0xFF).toByte(),
            ((plainCrc32 ushr 24) and 0xFF).toByte(),
        )
        val mac = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(hmacKey, "HmacSHA256"))
        }
        val digest = mac.doFinal(crcBytes)
        var folded = 0
        for (i in digest.indices) {
            folded = folded xor ((digest[i].toInt() and 0xFF) shl ((i and 3) * 8))
        }
        return folded
    }

    fun deriveRar4KeyAndIv(password: String, salt: ByteArray): Pair<ByteArray, ByteArray> {
        require(salt.size == 8) { "Invalid RAR4 salt length: ${salt.size}" }
        val pwUtf16 = password.toByteArray(Charsets.UTF_16LE)
        val material = ByteArray(pwUtf16.size + 8)
        System.arraycopy(pwUtf16, 0, material, 0, pwUtf16.size)
        System.arraycopy(salt, 0, material, pwUtf16.size, 8)

        val sha1 = MessageDigest.getInstance("SHA-1")
        val iv = ByteArray(16)
        val counter = ByteArray(3)

        for (i in 0 until 0x40000) {
            sha1.update(material)
            counter[0] = (i and 0xFF).toByte()
            counter[1] = ((i ushr 8) and 0xFF).toByte()
            counter[2] = ((i ushr 16) and 0xFF).toByte()
            sha1.update(counter)

            if ((i and 0x3FFF) == 0) {
                val cloned = (sha1.clone() as MessageDigest).digest()
                iv[i ushr 14] = cloned[19]
            }
        }

        val finalDigest = sha1.digest()
        val aesKey = ByteArray(16)
        for (w in 0 until 4) {
            aesKey[w * 4 + 0] = finalDigest[w * 4 + 3]
            aesKey[w * 4 + 1] = finalDigest[w * 4 + 2]
            aesKey[w * 4 + 2] = finalDigest[w * 4 + 1]
            aesKey[w * 4 + 3] = finalDigest[w * 4 + 0]
        }
        return Pair(aesKey, iv)
    }

    fun wrapEncryptedStream(
        encryptedInput: InputStream,
        spec: RarEncryptionSpec,
        password: String?,
    ): Pair<InputStream, ByteArray?> {
        require(!password.isNullOrEmpty()) { "Archive entry is encrypted, but no password was provided" }

        return when (spec) {
            is RarEncryptionSpec.LegacyCipher ->
                throw UnsupportedOperationException("RAR 1.3/1.5/2.0 encryption (unpack version ${spec.unpackVersion}) is not supported")
            is RarEncryptionSpec.Rar5Aes256 -> {
                val derived = deriveAndVerifyRar5Keys(password, spec)
                val cipher = Cipher.getInstance("AES/CBC/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, SecretKeySpec(derived.aesKey, "AES"), IvParameterSpec(spec.iv))
                }
                val hmacKey = if (spec.useHmac) derived.hmacKey else null
                Pair(CipherInputStream(encryptedInput, cipher), hmacKey)
            }
            is RarEncryptionSpec.Rar4Aes128 -> {
                val (aesKey, iv) = deriveRar4KeyAndIv(password, spec.salt)
                val cipher = Cipher.getInstance("AES/CBC/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
                }
                Pair(CipherInputStream(encryptedInput, cipher), null)
            }
        }
    }
}
