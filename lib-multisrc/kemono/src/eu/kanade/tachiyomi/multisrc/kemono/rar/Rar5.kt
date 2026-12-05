package eu.kanade.tachiyomi.multisrc.kemono.rar

import java.io.InputStream
import java.io.OutputStream

internal val NULL_INPUT_STREAM = object : InputStream() {
    override fun read(): Int = -1
    override fun read(b: ByteArray, off: Int, len: Int): Int = if (len == 0) 0 else -1
}

object Rar5Filters {
    private const val E8_FILE_SIZE = 0x1000000

    fun delta(channels: Int): RarBlockFilter = RarBlockFilter { window, windowMask, blockStart, length, _ ->
        require(channels in 1..32) { "Invalid RAR5 Delta channel count: $channels" }
        val src = extractWindowBlock(window, windowMask, blockStart, length)
        val out = ByteArray(length)
        var srcPos = 0

        for (ch in 0 until channels) {
            var prevByte = 0
            var dstPos = ch
            while (dstPos < length) {
                prevByte = (prevByte - (src[srcPos++].toInt() and 0xFF)) and 0xFF
                out[dstPos] = prevByte.toByte()
                dstPos += channels
            }
        }
        out
    }

    fun x86E8E9(includeE9: Boolean): RarBlockFilter = RarBlockFilter { window, windowMask, blockStart, length, fileOffset ->
        val data = extractWindowBlock(window, windowMask, blockStart, length)
        var i = 0
        val limit = length - 4
        while (i < limit) {
            val op = data[i++].toInt() and 0xFF
            if (op == 0xE8 || (includeE9 && op == 0xE9)) {
                val curFileOffset = ((fileOffset + i.toLong()) and 0xFFFFFFL).toInt()
                val addr = (data[i].toInt() and 0xFF) or
                    ((data[i + 1].toInt() and 0xFF) shl 8) or
                    ((data[i + 2].toInt() and 0xFF) shl 16) or
                    ((data[i + 3].toInt() and 0xFF) shl 24)

                val fixedAddr: Int? = when {
                    Integer.compareUnsigned(addr, E8_FILE_SIZE) < 0 -> addr - curFileOffset
                    addr < 0 && (addr + curFileOffset) >= 0 -> addr + E8_FILE_SIZE
                    else -> null
                }

                if (fixedAddr != null) {
                    data[i] = (fixedAddr and 0xFF).toByte()
                    data[i + 1] = ((fixedAddr ushr 8) and 0xFF).toByte()
                    data[i + 2] = ((fixedAddr ushr 16) and 0xFF).toByte()
                    data[i + 3] = ((fixedAddr ushr 24) and 0xFF).toByte()
                }
                i += 4
            }
        }
        data
    }

    fun arm(): RarBlockFilter = RarBlockFilter { window, windowMask, blockStart, length, fileOffset ->
        val data = extractWindowBlock(window, windowMask, blockStart, length)
        var i = 0
        val limit = length - 3
        while (i < limit) {
            if ((data[i + 3].toInt() and 0xFF) == 0xEB) {
                var offset = (data[i].toInt() and 0xFF) or
                    ((data[i + 1].toInt() and 0xFF) shl 8) or
                    ((data[i + 2].toInt() and 0xFF) shl 16)

                offset -= ((fileOffset + i.toLong()) ushr 2).toInt()

                data[i] = (offset and 0xFF).toByte()
                data[i + 1] = ((offset ushr 8) and 0xFF).toByte()
                data[i + 2] = ((offset ushr 16) and 0xFF).toByte()
            }
            i += 4
        }
        data
    }
}

data class Rar5CompressionInfo(
    val version: Int,
    val isSolid: Boolean,
    val method: Int,
    val dictSize: Int,
    val extraDist: Boolean,
) {
    companion object {
        private const val FCI_RAR5_COMPAT = 0x00100000L

        fun parse(compInfo: Long): Rar5CompressionInfo {
            val version = (compInfo and 0x3FL).toInt()
            val isSolid = (compInfo and 0x40L) != 0L
            val method = ((compInfo ushr 7) and 0x07L).toInt()
            val dictBits = ((compInfo ushr 10) and (if (version == 0) 0x0FL else 0x1FL)).toInt()
            val dictFrac = if (version == 1) ((compInfo ushr 15) and 0x1FL).toInt() else 0

            val baseDict = 0x20000L shl dictBits
            val totalDict = baseDict + (baseDict / 32L) * dictFrac.toLong()
            val clampedDict = totalDict.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

            return Rar5CompressionInfo(
                version = version,
                isSolid = isSolid,
                method = method,
                dictSize = clampedDict,
                extraDist = version == 1 && (compInfo and FCI_RAR5_COMPAT) == 0L,
            )
        }
    }
}

class Rar5Decoder(
    dictSize: Int,
    maxDictionarySize: Long = 256L * 1024L * 1024L,
) : RarStreamDecoder {
    companion object {
        private const val NC = 306
        private const val DCB = 64
        private const val DCX = 80
        private const val LDC = 16
        private const val RC = 44
        private const val MAX_FILTER_BLOCK_SIZE = 0x400000
    }

    private val window = RarDecodeWindow(dictSize, maxDictionarySize)
    private val bitReader = RarBitReader(NULL_INPUT_STREAM)

    private val bitLengthTable = RarHuffmanDecoder()
    private val mainTable = RarHuffmanDecoder()
    private val distTable = RarHuffmanDecoder()
    private val lowDistTable = RarHuffmanDecoder()
    private val repDistTable = RarHuffmanDecoder()
    private val codeLengths = IntArray(NC + DCX + LDC + RC)
    private var tablesInitialized = false

    private val oldDist = IntArray(4)
    private var lastLength = 0
    private var extraDist = false

    fun resetState() {
        window.resetForNewFile(keepHistory = false)
        oldDist.fill(0)
        lastLength = 0
        tablesInitialized = false
    }

    override fun ensureWindowSize(requestedDictSize: Int, maxDictionarySize: Long) {
        window.ensureSize(requestedDictSize, maxDictionarySize)
    }

    override fun decodeEntryStream(
        packedInput: InputStream,
        packedSize: Long,
        unpackedSize: Long,
        method: Int,
        isSolid: Boolean,
        isEncrypted: Boolean,
        out: OutputStream,
        extraDist: Boolean,
    ): Long = decodeFile(
        packedInput = packedInput,
        packedSize = packedSize,
        unpackedSize = unpackedSize,
        method = method,
        isSolid = isSolid,
        isEncrypted = isEncrypted,
        out = out,
        extraDist = extraDist,
    )

    fun decodeFile(
        packedInput: InputStream,
        packedSize: Long,
        unpackedSize: Long,
        method: Int,
        isSolid: Boolean,
        isEncrypted: Boolean = false,
        out: OutputStream,
        extraDist: Boolean = false,
    ): Long {
        this.extraDist = extraDist
        if (!isSolid) {
            resetState()
        } else {
            window.resetForNewFile(keepHistory = true)
        }

        val fileBasePos = window.writePos

        if (method == 0) {
            var totalWritten = 0L
            packedInput.copyRarStoredStream(packedSize, unpackedSize, isEncrypted, "RAR5") { buf, off, len ->
                window.writeBytes(buf, off, len)
                totalWritten += window.flushTo(out, fileBasePos)
            }
            return totalWritten
        }

        require(method in 1..5) { "Unsupported RAR5 compression method: $method" }

        if (unpackedSize == 0L && packedSize == 0L) {
            return 0L
        }

        bitReader.reset(packedInput)
        var totalWritten = 0L

        while (true) {
            val isLastBlock = decodeNextBlock(fileBasePos, unpackedSize, out) { flushed ->
                totalWritten += flushed
            }
            if (isLastBlock) break
        }

        totalWritten += window.flushTo(out, fileBasePos)
        require(totalWritten == unpackedSize) {
            "RAR5 unpacked size mismatch: expected $unpackedSize bytes, decoded $totalWritten bytes"
        }
        return totalWritten
    }

    private fun decodeNextBlock(
        fileBasePos: Long,
        expectedUnpackedSize: Long,
        out: OutputStream,
        onFlushed: (Long) -> Unit,
    ): Boolean {
        bitReader.alignByte()

        val blockFlags = bitReader.readBits(8)
        val byteCount = ((blockFlags ushr 3) and 0x03) + 1
        require(byteCount != 4) { "Invalid RAR5 block header byteCount: $byteCount" }

        val blockBitSize = (blockFlags and 0x07) + 1
        val isLastBlock = (blockFlags and 0x40) != 0
        val tablePresent = (blockFlags and 0x80) != 0

        val expectedChecksum = bitReader.readBits(8)

        var blockSize = 0L
        var calcChecksum = 0x5A xor blockFlags
        for (i in 0 until byteCount) {
            val b = bitReader.readBits(8)
            blockSize = blockSize or (b.toLong() shl (8 * i))
            calcChecksum = calcChecksum xor b
        }

        require((calcChecksum and 0xFF) == expectedChecksum) {
            "RAR5 block header checksum mismatch (expected=0x${expectedChecksum.toString(16)}, " +
                "actual=0x${(calcChecksum and 0xFF).toString(16)})"
        }

        val blockStartBit = bitReader.totalBitsRead
        // Block size counts whole bytes; the last byte holds only blockBitSize valid bits.
        val blockEndBit = blockStartBit + (blockSize - 1L) * 8L + blockBitSize

        if (tablePresent) {
            readHuffmanTables()
        }
        require(tablesInitialized) { "RAR5 compressed block missing initial Huffman tables" }

        while (bitReader.totalBitsRead < blockEndBit) {
            val sym = mainTable.readSym(bitReader)

            when {
                sym < 256 -> {
                    window.writeByte(sym)
                }

                sym == 256 -> {
                    readAndScheduleFilter()
                }

                sym == 257 -> {
                    if (lastLength > 0) {
                        window.copyBytes(oldDist[0], lastLength)
                    }
                }

                sym in 258..261 -> {
                    val distIdx = sym - 258
                    val distance = oldDist[distIdx]
                    for (i in distIdx downTo 1) {
                        oldDist[i] = oldDist[i - 1]
                    }
                    oldDist[0] = distance

                    val length = slotToLength(repDistTable.readSym(bitReader))
                    lastLength = length
                    window.copyBytes(distance, length)
                }

                sym in 262 until NC -> {
                    var length = slotToLength(sym - 262)
                    val distSlot = distTable.readSym(bitReader)
                    val distance64 = decodeDistance(distSlot)
                    require(distance64 <= window.size.toLong()) {
                        "RAR5 match distance $distance64 exceeds the dictionary (${window.size})"
                    }
                    val distance = distance64.toInt()

                    if (distance > 0x100) {
                        length++
                        if (distance > 0x2000) {
                            length++
                            if (distance > 0x40000) {
                                length++
                            }
                        }
                    }

                    oldDist[3] = oldDist[2]
                    oldDist[2] = oldDist[1]
                    oldDist[1] = oldDist[0]
                    oldDist[0] = distance
                    lastLength = length

                    window.copyBytes(distance, length)
                }

                else -> throw IllegalStateException("Unexpected RAR5 main Huffman symbol: $sym")
            }

            if (window.availableToFlush() >= 65536L) {
                onFlushed(window.flushTo(out, fileBasePos))
            }

            val decodedSoFar = window.writePos - fileBasePos
            require(decodedSoFar <= expectedUnpackedSize) {
                "RAR5 stream exceeded expected unpacked size ($decodedSoFar > $expectedUnpackedSize)"
            }
        }

        require(bitReader.totalBitsRead <= blockEndBit) {
            "RAR5 block overran declared size by ${bitReader.totalBitsRead - blockEndBit} bits"
        }

        onFlushed(window.flushTo(out, fileBasePos))
        return isLastBlock
    }

    private fun readHuffmanTables() {
        val distCodes = if (extraDist) DCX else DCB
        val totalCodes = NC + distCodes + LDC + RC
        val lengths = bitReader.readHuffmanCodeLengths(totalCodes, bitLengthTable, dstLengths = codeLengths)

        mainTable.init(lengths, 0, NC)
        distTable.init(lengths, NC, distCodes)
        lowDistTable.init(lengths, NC + distCodes, LDC)
        repDistTable.init(lengths, NC + distCodes + LDC, RC)
        tablesInitialized = true
    }

    private fun slotToLength(slot: Int): Int {
        if (slot < 8) return slot + 2
        val lBits = slot / 4 - 1
        val base = (4 or (slot and 3)) shl lBits
        return base + bitReader.readBits(lBits) + 2
    }

    private fun decodeDistance(distSlot: Int): Long {
        if (distSlot < 4) return distSlot + 1L
        val dBits = distSlot / 2 - 1
        val base = (2L or (distSlot and 1).toLong()) shl dBits
        return if (dBits >= 4) {
            var high = 0L
            if (dBits > 4) {
                // Up to 35 extra bits; readBits only returns 32 at a time.
                var left = dBits - 4
                while (left > 0) {
                    val chunk = minOf(left, 16)
                    high = (high shl chunk) or bitReader.readBits(chunk).toLong()
                    left -= chunk
                }
                high = high shl 4
            }
            val low = lowDistTable.readSym(bitReader)
            base + high + low + 1L
        } else {
            base + bitReader.readBits(dBits) + 1L
        }
    }

    private fun readFilterData(): Int {
        val byteCount = bitReader.readBits(2) + 1
        var value = 0
        for (i in 0 until byteCount) {
            value = value or (bitReader.readBits(8) shl (8 * i))
        }
        return value
    }

    private fun readAndScheduleFilter() {
        val blockStartRel = readFilterData()
        val blockLength = readFilterData().toLong() and 0xFFFFFFFFL
        val filterType = bitReader.readBits(3)
        val channels = if (filterType == 0) bitReader.readBits(5) + 1 else 0

        if (blockLength == 0L || blockLength > MAX_FILTER_BLOCK_SIZE) return

        val filter: RarBlockFilter = when (filterType) {
            0 -> Rar5Filters.delta(channels)
            1 -> Rar5Filters.x86E8E9(includeE9 = false)
            2 -> Rar5Filters.x86E8E9(includeE9 = true)
            3 -> Rar5Filters.arm()
            else -> throw UnsupportedOperationException("Unsupported RAR5 filter type: $filterType")
        }

        val startPos = window.writePos + (blockStartRel.toLong() and 0xFFFFFFFFL)
        window.addFilter(startPos, blockLength.toInt(), filter)
    }
}
