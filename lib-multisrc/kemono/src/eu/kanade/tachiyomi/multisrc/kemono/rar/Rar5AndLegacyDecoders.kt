package eu.kanade.tachiyomi.multisrc.kemono.rar

import java.io.InputStream
import java.io.OutputStream
import kotlin.math.abs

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

class Rar20Decoder(
    dictSize: Int = 1024 * 1024,
    maxDictionarySize: Long = 256L * 1024L * 1024L,
) : RarStreamDecoder {
    companion object {
        private const val NC20 = 298
        private const val DC20 = 48
        private const val RC20 = 28
        private const val BC20 = 19
        private const val MC20 = 257

        private val L_DECODE_20 = intArrayOf(
            0, 1, 2, 3, 4, 5, 6, 7, 8, 10, 12, 14, 16, 20, 24, 28,
            32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224,
        )
        private val L_BITS_20 = intArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2,
            3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5,
        )
        private val SHORT_DIST_20 = intArrayOf(0, 4, 8, 16, 32, 64, 128, 192)
        private val SHORT_BITS_20 = intArrayOf(2, 2, 3, 4, 5, 6, 6, 6)

        private val D_DECODE_20 = IntArray(DC20) { i ->
            when {
                i < 4 -> i
                i < 36 -> (2 + (i and 1)) shl ((i - 2) / 2)
                else -> 262144 + (i - 36) * 65536
            }
        }
        private val D_BITS_20 = IntArray(DC20) { i ->
            when {
                i < 4 -> 0
                i < 36 -> (i - 2) / 2
                else -> 16
            }
        }
    }

    private inner class AudioChannelState {
        var k1 = 0
        var k2 = 0
        var k3 = 0
        var k4 = 0
        var k5 = 0
        var d1 = 0
        var d2 = 0
        var d3 = 0
        var d4 = 0
        var lastDelta = 0
        val dif = IntArray(11)
        var byteCount = 0
        var lastByte = 0

        fun reset() {
            k1 = 0
            k2 = 0
            k3 = 0
            k4 = 0
            k5 = 0
            d1 = 0
            d2 = 0
            d3 = 0
            d4 = 0
            lastDelta = 0
            dif.fill(0)
            byteCount = 0
            lastByte = 0
        }

        fun decodeSample(deltaByte: Int): Int {
            byteCount++
            d4 = d3
            d3 = d2
            d2 = lastDelta - d1
            d1 = lastDelta

            var pch = 8 * lastByte + k1 * d1 + k2 * d2 + k3 * d3 + k4 * d4 + k5 * channelDelta
            pch = (pch ushr 3) and 0xFF
            val ch = (pch - deltaByte) and 0xFF

            val d = deltaByte.toByte().toInt() shl 3
            dif[0] += abs(d)
            dif[1] += abs(d - d1)
            dif[2] += abs(d + d1)
            dif[3] += abs(d - d2)
            dif[4] += abs(d + d2)
            dif[5] += abs(d - d3)
            dif[6] += abs(d + d3)
            dif[7] += abs(d - d4)
            dif[8] += abs(d + d4)
            dif[9] += abs(d - channelDelta)
            dif[10] += abs(d + channelDelta)

            lastDelta = (ch - lastByte).toByte().toInt()
            channelDelta = lastDelta
            lastByte = ch

            if ((byteCount and 0x1F) == 0) {
                var minDif = dif[0]
                var numMinDif = 0
                dif[0] = 0
                for (i in 1..10) {
                    if (dif[i] < minDif) {
                        minDif = dif[i]
                        numMinDif = i
                    }
                    dif[i] = 0
                }
                when (numMinDif) {
                    1 -> if (k1 >= -16) k1--
                    2 -> if (k1 < 16) k1++
                    3 -> if (k2 >= -16) k2--
                    4 -> if (k2 < 16) k2++
                    5 -> if (k3 >= -16) k3--
                    6 -> if (k3 < 16) k3++
                    7 -> if (k4 >= -16) k4--
                    8 -> if (k4 < 16) k4++
                    9 -> if (k5 >= -16) k5--
                    10 -> if (k5 < 16) k5++
                }
            }
            return ch
        }
    }

    private val window = RarDecodeWindow(dictSize, maxDictionarySize)
    private val bitReader = RarBitReader(NULL_INPUT_STREAM)
    private val bitLengthTable = RarHuffmanDecoder()
    private val mainTable = RarHuffmanDecoder()
    private val distTable = RarHuffmanDecoder()
    private val repDistTable = RarHuffmanDecoder()
    private val audioTables = Array(4) { RarHuffmanDecoder() }
    private val audioStates = Array(4) { AudioChannelState() }

    private val oldTable20 = IntArray(4 * MC20)
    private val oldDist = IntArray(4)
    private var oldDistPtr = 0
    private var lastDist = 0
    private var lastLength = 0
    private var audioMode = false
    private var numChannels = 1
    private var curChannel = 0
    private var channelDelta = 0
    private var tablesInitialized = false

    fun resetState() {
        window.resetForNewFile(keepHistory = false)
        oldTable20.fill(0)
        oldDist.fill(0)
        oldDistPtr = 0
        lastDist = 0
        lastLength = 0
        audioMode = false
        numChannels = 1
        curChannel = 0
        channelDelta = 0
        tablesInitialized = false
        audioStates.forEach { it.reset() }
    }

    private fun copyString20(length: Int, distance: Int) {
        lastDist = distance
        oldDist[oldDistPtr++ and 3] = distance
        lastLength = length
        window.copyBytes(distance, length)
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
    )

    fun decodeFile(
        packedInput: InputStream,
        packedSize: Long,
        unpackedSize: Long,
        method: Int,
        isSolid: Boolean,
        isEncrypted: Boolean = false,
        out: OutputStream,
    ): Long {
        val normMethod = if (method >= 0x30) method - 0x30 else method
        if (!isSolid) resetState() else window.resetForNewFile(keepHistory = true)
        val fileBasePos = window.writePos

        if (normMethod == 0) {
            var written = 0L
            packedInput.copyRarStoredStream(packedSize, unpackedSize, isEncrypted, "RAR 2.0") { buf, off, len ->
                window.writeBytes(buf, off, len)
                written += window.flushTo(out, fileBasePos)
            }
            return written
        }

        if (unpackedSize == 0L && packedSize == 0L) return 0L
        bitReader.reset(packedInput)
        if (!isSolid || !tablesInitialized) {
            readTables20()
        }

        var totalWritten = 0L
        while ((window.writePos - fileBasePos) < unpackedSize) {
            if (audioMode) {
                val sym = audioTables[curChannel].readSym(bitReader)
                if (sym == 256) {
                    readTables20()
                    continue
                }
                val sample = audioStates[curChannel].decodeSample(sym)
                window.writeByte(sample)
                if (++curChannel >= numChannels) curChannel = 0
            } else {
                val sym = mainTable.readSym(bitReader)
                when {
                    sym < 256 -> window.writeByte(sym)
                    sym == 256 -> {
                        if (lastLength > 0) {
                            copyString20(lastLength, lastDist)
                        }
                    }
                    sym in 257..260 -> {
                        val dist = oldDist[(oldDistPtr - (sym - 256)) and 3]
                        val lenSlot = repDistTable.readSym(bitReader)
                        var len = L_DECODE_20[lenSlot] + bitReader.readBits(L_BITS_20[lenSlot]) + 2
                        if (dist >= 0x101) {
                            len++
                            if (dist >= 0x2000) {
                                len++
                                if (dist >= 0x40000) len++
                            }
                        }
                        copyString20(len, dist)
                    }
                    sym in 261..268 -> {
                        val idx = sym - 261
                        val dist = SHORT_DIST_20[idx] + bitReader.readBits(SHORT_BITS_20[idx]) + 1
                        copyString20(2, dist)
                    }
                    sym == 269 -> readTables20()
                    sym in 270 until NC20 -> {
                        val lenSlot = sym - 270
                        var len = L_DECODE_20[lenSlot] + bitReader.readBits(L_BITS_20[lenSlot]) + 3
                        val distSlot = distTable.readSym(bitReader)
                        val dist = D_DECODE_20[distSlot] + bitReader.readBits(D_BITS_20[distSlot]) + 1
                        if (dist >= 0x2000) {
                            len++
                            if (dist >= 0x40000) len++
                        }
                        copyString20(len, dist)
                    }
                    else -> throw IllegalStateException("Unexpected RAR 2.0 symbol: $sym")
                }
            }

            if (window.availableToFlush() >= 65536L && totalWritten < unpackedSize) {
                totalWritten += window.flushTo(out, fileBasePos, unpackedSize - totalWritten)
            }
        }

        if (totalWritten < unpackedSize) {
            totalWritten += window.flushTo(out, fileBasePos, unpackedSize - totalWritten)
        }
        require(totalWritten == unpackedSize) {
            "RAR 2.0 unpacked size mismatch: expected $unpackedSize bytes, decoded $totalWritten bytes"
        }
        return totalWritten
    }

    private fun readTables20() {
        val bitField = bitReader.peek16Padded(16) and 0xFFFF
        audioMode = (bitField and 0x8000) != 0
        if ((bitField and 0x4000) == 0) {
            oldTable20.fill(0)
        }
        bitReader.consumeBits(2)

        if (audioMode) {
            numChannels = ((bitField ushr 12) and 3) + 1
            if (curChannel >= numChannels) curChannel = 0
            bitReader.consumeBits(2)
        }

        val bitLengths = IntArray(BC20) { bitReader.readBits(4) }
        bitLengthTable.init(bitLengths)

        val tableSize = if (audioMode) numChannels * MC20 else (NC20 + DC20 + RC20)
        val newLengths = IntArray(tableSize)

        var i = 0
        while (i < tableSize) {
            val sym = bitLengthTable.readSym(bitReader)
            when {
                sym < 16 -> {
                    newLengths[i] = (sym + oldTable20[i]) and 15
                    i++
                }
                sym == 16 -> {
                    require(i > 0) { "RAR 2.0 Huffman repeat code (16) at index 0" }
                    val rep = bitReader.readBits(2) + 3
                    val prev = newLengths[i - 1]
                    val end = minOf(tableSize, i + rep)
                    while (i < end) newLengths[i++] = prev
                }
                sym == 17 -> {
                    val rep = bitReader.readBits(3) + 3
                    val end = minOf(tableSize, i + rep)
                    while (i < end) newLengths[i++] = 0
                }
                sym == 18 -> {
                    val rep = bitReader.readBits(7) + 11
                    val end = minOf(tableSize, i + rep)
                    while (i < end) newLengths[i++] = 0
                }
            }
        }

        System.arraycopy(newLengths, 0, oldTable20, 0, tableSize)
        if (audioMode) {
            for (ch in 0 until numChannels) {
                audioTables[ch].init(newLengths, ch * MC20, MC20)
            }
        } else {
            mainTable.init(newLengths, 0, NC20)
            distTable.init(newLengths, NC20, DC20)
            repDistTable.init(newLengths, NC20 + DC20, RC20)
        }
        tablesInitialized = true
    }
}

class Rar15Decoder : RarStreamDecoder {
    companion object {
        private val SHORT_LEN_1 = intArrayOf(1, 3, 4, 4, 5, 6, 7, 8, 8, 4, 4, 5, 6, 6, 4, 0)
        private val SHORT_XOR_1 = intArrayOf(0, 0xA0, 0xD0, 0xE0, 0xF0, 0xF8, 0xFC, 0xFE, 0xFF, 0xC0, 0x80, 0x90, 0x98, 0x9C, 0xB0)
        private val SHORT_LEN_2 = intArrayOf(2, 3, 3, 3, 4, 4, 5, 6, 6, 4, 4, 5, 6, 6, 4, 0)
        private val SHORT_XOR_2 = intArrayOf(0, 0x40, 0x60, 0xA0, 0xD0, 0xE0, 0xF0, 0xF8, 0xFC, 0xC0, 0x80, 0x90, 0x98, 0x9C, 0xB0)

        private val DEC_L1 = intArrayOf(0x8000, 0xA000, 0xC000, 0xD000, 0xE000, 0xEA00, 0xEE00, 0xF000, 0xF200, 0xF200, 0xFFFF)
        private val POS_L1 = intArrayOf(0, 0, 0, 2, 3, 5, 7, 11, 16, 20, 24, 32, 32)

        private val DEC_L2 = intArrayOf(0xA000, 0xC000, 0xD000, 0xE000, 0xEA00, 0xEE00, 0xF000, 0xF200, 0xF240, 0xFFFF)
        private val POS_L2 = intArrayOf(0, 0, 0, 0, 5, 7, 9, 13, 18, 22, 26, 34, 36)

        private val DEC_HF0 = intArrayOf(0x8000, 0xC000, 0xE000, 0xF200, 0xF200, 0xF200, 0xF200, 0xF200, 0xFFFF)
        private val POS_HF0 = intArrayOf(0, 0, 0, 0, 0, 8, 16, 24, 33, 33, 33, 33, 33)

        private val DEC_HF1 = intArrayOf(0x2000, 0xC000, 0xE000, 0xF000, 0xF200, 0xF200, 0xF7E0, 0xFFFF)
        private val POS_HF1 = intArrayOf(0, 0, 0, 0, 0, 0, 4, 44, 60, 76, 80, 80, 127)

        private val DEC_HF2 = intArrayOf(0x1000, 0x2400, 0x8000, 0xC000, 0xFA00, 0xFFFF, 0xFFFF, 0xFFFF)
        private val POS_HF2 = intArrayOf(0, 0, 0, 0, 0, 0, 2, 7, 53, 117, 233, 0, 0)

        private val DEC_HF3 = intArrayOf(0x800, 0x2400, 0xEE00, 0xFE80, 0xFFFF, 0xFFFF, 0xFFFF)
        private val POS_HF3 = intArrayOf(0, 0, 0, 0, 0, 0, 0, 2, 16, 218, 251, 0, 0)

        private val DEC_HF4 = intArrayOf(0xFF00, 0xFFFF, 0xFFFF, 0xFFFF, 0xFFFF, 0xFFFF)
        private val POS_HF4 = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 255, 0, 0, 0)
    }

    private val window = RarDecodeWindow(65536, 0x40000L)
    private val bitReader = RarBitReader(NULL_INPUT_STREAM)
    private val chSet = IntArray(256)
    private val chSetA = IntArray(256)
    private val chSetB = IntArray(256)
    private val chSetC = IntArray(256)
    private val place = IntArray(256)
    private val placeA = IntArray(256)
    private val placeB = IntArray(256)
    private val placeC = IntArray(256)
    private val nToPl = IntArray(256)
    private val nToPlB = IntArray(256)
    private val nToPlC = IntArray(256)
    private val oldDist = IntArray(4)
    private val shortLen1 = SHORT_LEN_1.copyOf()
    private val shortLen2 = SHORT_LEN_2.copyOf()

    private var oldDistPtr = 0
    private var lastDist = 0
    private var lastLength = 0
    private var flagBuf = 0
    private var flagCnt = 0
    private var avrPlc = 0
    private var avrPlcB = 0
    private var avrLn1 = 0
    private var avrLn2 = 0
    private var avrLn3 = 0
    private var buf60 = 0
    private var numHuf = 0
    private var stMode = false
    private var lCount = 0
    private var nhfb = 0
    private var nlzb = 0
    private var maxDist3 = 0

    override fun ensureWindowSize(requestedDictSize: Int, maxDictionarySize: Long) {}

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
    )

    fun resetState() {
        window.resetForNewFile(keepHistory = false)
        oldDist.fill(0)
        oldDistPtr = 0
        lastDist = 0
        lastLength = 0
        flagBuf = 0
        flagCnt = 0
        avrPlc = 0x3500
        avrPlcB = 0
        avrLn1 = 0
        avrLn2 = 0
        avrLn3 = 0
        buf60 = 0
        numHuf = 0
        stMode = false
        lCount = 0
        nhfb = 0x80
        nlzb = 0x80
        maxDist3 = 0x2001
        initHuff()
    }

    private fun initHuff() {
        for (i in 0 until 256) {
            place[i] = i
            placeA[i] = i
            placeB[i] = i
            placeC[i] = i
            chSet[i] = i shl 8
            chSetA[i] = i
            chSetB[i] = i shl 8
            chSetC[i] = ((i.inv() + 1) and 0xFF) shl 8
        }
        nToPl.fill(0)
        nToPlB.fill(0)
        nToPlC.fill(0)
        corrHuff(chSetB, nToPlB)
    }

    private fun corrHuff(charSet: IntArray, numToPlace: IntArray) {
        var pos = 0
        for (i in 7 downTo 0) {
            repeat(32) {
                charSet[pos] = (charSet[pos] and -256) or i
                pos++
            }
        }
        numToPlace.fill(0)
        for (i in 6 downTo 0) {
            numToPlace[i] = (7 - i) * 32
        }
    }

    private fun decodeNum(num: Int, startBits: Int, decTab: IntArray, posTab: IntArray): Int {
        val n = num and 0xFFF0
        var i = 0
        var bits = startBits
        while (decTab[i] <= n) {
            bits++
            i++
        }
        bitReader.readBits(bits)
        val base = if (i > 0) decTab[i - 1] else 0
        return ((n - base) ushr (16 - bits)) + posTab[bits]
    }

    private fun getFlagsBuf() {
        val flagsPlace = decodeNum(bitReader.peek16Padded(16) and 0xFFFF, 5, DEC_HF2, POS_HF2)
        var flags: Int
        var newFlagsPlace: Int
        while (true) {
            flags = chSetC[flagsPlace]
            flagBuf = flags ushr 8
            newFlagsPlace = nToPlC[flags and 0xFF]++
            flags++
            if ((flags and 0xFF) != 0) break
            corrHuff(chSetC, nToPlC)
        }
        chSetC[flagsPlace] = chSetC[newFlagsPlace]
        chSetC[newFlagsPlace] = flags
    }

    private fun oldCopyString(distance: Int, length: Int) {
        if (distance in 1..window.size) {
            window.copyBytes(distance, length)
        } else {
            repeat(length) {
                window.writeByte(window.readByteAt(window.writePos - distance.toLong()))
            }
        }
    }

    fun decodeFile(
        packedInput: InputStream,
        packedSize: Long,
        unpackedSize: Long,
        method: Int,
        isSolid: Boolean,
        isEncrypted: Boolean = false,
        out: OutputStream,
    ): Long {
        val normMethod = if (method >= 0x30) method - 0x30 else method
        if (!isSolid) {
            resetState()
        } else {
            window.resetForNewFile(keepHistory = true)
            flagCnt = 0
            flagBuf = 0
            stMode = false
            lCount = 0
        }
        val fileBasePos = window.writePos

        if (normMethod == 0) {
            var written = 0L
            packedInput.copyRarStoredStream(packedSize, unpackedSize, isEncrypted, "RAR 1.5") { buf, off, len ->
                window.writeBytes(buf, off, len)
                written += window.flushTo(out, fileBasePos)
            }
            return written
        }

        if (unpackedSize == 0L && packedSize == 0L) return 0L

        bitReader.reset(packedInput)
        if (unpackedSize > 0L) {
            getFlagsBuf()
            flagCnt = 8
        }

        var totalWritten = 0L
        while ((window.writePos - fileBasePos) < unpackedSize) {
            if (stMode) {
                huffDecode()
            } else {
                if (--flagCnt < 0) {
                    getFlagsBuf()
                    flagCnt = 7
                }

                if ((flagBuf and 0x80) != 0) {
                    flagBuf = (flagBuf shl 1) and 0xFF
                    if (nlzb > nhfb) longLZ() else huffDecode()
                } else {
                    flagBuf = (flagBuf shl 1) and 0xFF
                    if (--flagCnt < 0) {
                        getFlagsBuf()
                        flagCnt = 7
                    }
                    if ((flagBuf and 0x80) != 0) {
                        flagBuf = (flagBuf shl 1) and 0xFF
                        if (nlzb > nhfb) huffDecode() else longLZ()
                    } else {
                        flagBuf = (flagBuf shl 1) and 0xFF
                        shortLZ()
                    }
                }
            }

            if (window.availableToFlush() >= 32768L && totalWritten < unpackedSize) {
                totalWritten += window.flushTo(out, fileBasePos, unpackedSize - totalWritten)
            }
        }

        if (totalWritten < unpackedSize) {
            totalWritten += window.flushTo(out, fileBasePos, unpackedSize - totalWritten)
        }
        require(totalWritten == unpackedSize) {
            "RAR 1.5 unpacked size mismatch: expected $unpackedSize bytes, decoded $totalWritten bytes"
        }
        return totalWritten
    }

    private fun shortLZ() {
        numHuf = 0
        var bitField = bitReader.peek16Padded(16) and 0xFFFF
        if (lCount == 2) {
            bitReader.readBits(1)
            if (bitField >= 0x8000) {
                oldCopyString(lastDist, lastLength)
                return
            }
            bitField = (bitField shl 1) and 0xFFFF
            lCount = 0
        }

        bitField = bitField ushr 8
        shortLen1[1] = buf60 + 3
        shortLen2[3] = buf60 + 3

        var length = 0
        if (avrLn1 < 37) {
            while (((bitField xor SHORT_XOR_1[length]) and ((0xFF ushr shortLen1[length]).inv() and 0xFF)) != 0) length++
            bitReader.readBits(shortLen1[length])
        } else {
            while (((bitField xor SHORT_XOR_2[length]) and ((0xFF ushr shortLen2[length]).inv() and 0xFF)) != 0) length++
            bitReader.readBits(shortLen2[length])
        }

        if (length >= 9) {
            if (length == 9) {
                lCount++
                oldCopyString(lastDist, lastLength)
                return
            }
            if (length == 14) {
                lCount = 0
                val len = decodeNum(bitReader.peek16Padded(16) and 0xFFFF, 3, DEC_L2, POS_L2) + 5
                val dist = bitReader.readBits(15) or 0x8000
                lastLength = len
                lastDist = dist
                oldCopyString(dist, len)
                return
            }

            lCount = 0
            val saveLength = length
            val dist = oldDist[(oldDistPtr - (length - 9)) and 3]
            var len = decodeNum(bitReader.peek16Padded(16) and 0xFFFF, 2, DEC_L1, POS_L1) + 2
            if (len == 0x101 && saveLength == 10) {
                buf60 = buf60 xor 1
                return
            }
            if (dist > 256) len++
            if (dist >= maxDist3) len++

            oldDist[oldDistPtr] = dist
            oldDistPtr = (oldDistPtr + 1) and 3
            lastLength = len
            lastDist = dist
            oldCopyString(dist, len)
            return
        }

        lCount = 0
        avrLn1 += length
        avrLn1 -= avrLn1 ushr 4

        var distancePlace = decodeNum(bitReader.peek16Padded(16) and 0xFFFF, 5, DEC_HF2, POS_HF2) and 0xFF
        var distance = chSetA[distancePlace]
        if (--distancePlace != -1) {
            placeA[distance]--
            val prevDist = chSetA[distancePlace]
            placeA[prevDist]++
            chSetA[distancePlace + 1] = prevDist
            chSetA[distancePlace] = distance
        }
        val finalLen = length + 2
        distance++
        oldDist[oldDistPtr] = distance
        oldDistPtr = (oldDistPtr + 1) and 3
        lastLength = finalLen
        lastDist = distance
        oldCopyString(distance, finalLen)
    }

    private fun longLZ() {
        numHuf = 0
        nlzb += 16
        if (nlzb > 0xFF) {
            nlzb = 0x90
            nhfb = nhfb ushr 1
        }

        val oldAvr2 = avrLn2
        val length = if (avrLn2 >= 122) {
            decodeNum(bitReader.peek16Padded(16) and 0xFFFF, 3, DEC_L2, POS_L2)
        } else if (avrLn2 >= 64) {
            decodeNum(bitReader.peek16Padded(16) and 0xFFFF, 2, DEC_L1, POS_L1)
        } else {
            val bf = bitReader.peek16Padded(16) and 0xFFFF
            if (bf < 0x100) {
                bitReader.readBits(16)
                bf
            } else {
                var i = 0
                while (((bf shl i) and 0x8000) == 0) i++
                bitReader.readBits(i + 1)
                i
            }
        }

        avrLn2 += length
        avrLn2 -= avrLn2 ushr 5

        val newDistancePlace = if (avrPlcB > 0x28FF) {
            decodeNum(bitReader.peek16Padded(16) and 0xFFFF, 5, DEC_HF2, POS_HF2)
        } else if (avrPlcB > 0x6FF) {
            decodeNum(bitReader.peek16Padded(16) and 0xFFFF, 5, DEC_HF1, POS_HF1)
        } else {
            decodeNum(bitReader.peek16Padded(16) and 0xFFFF, 4, DEC_HF0, POS_HF0)
        }

        avrPlcB += newDistancePlace
        avrPlcB -= avrPlcB ushr 8

        val idx = newDistancePlace and 0xFF
        var distance: Int
        var distancePlace: Int
        while (true) {
            distance = chSetB[idx]
            distancePlace = nToPlB[distance and 0xFF]++
            distance++
            if ((distance and 0xFF) == 0) {
                corrHuff(chSetB, nToPlB)
            } else {
                break
            }
        }

        chSetB[idx] = chSetB[distancePlace]
        chSetB[distancePlace] = distance

        distance = ((distance and 0xFF00) ushr 1) or bitReader.readBits(7)

        val oldAvr3 = avrLn3
        if (length != 1 && length != 4) {
            if (length == 0 && distance <= maxDist3) {
                avrLn3++
                avrLn3 -= avrLn3 ushr 8
            } else if (avrLn3 > 0) {
                avrLn3--
            }
        }

        var finalLen = length + 3
        if (distance >= maxDist3) finalLen++
        if (distance <= 256) finalLen += 8
        maxDist3 = if (oldAvr3 > 0xB0 || (avrPlc >= 0x2A00 && oldAvr2 < 0x40)) 0x7F00 else 0x2001

        oldDist[oldDistPtr] = distance
        oldDistPtr = (oldDistPtr + 1) and 3
        lastLength = finalLen
        lastDist = distance
        oldCopyString(distance, finalLen)
    }

    private fun huffDecode() {
        val bf = bitReader.peek16Padded(16) and 0xFFFF
        var bytePlace = when {
            avrPlc > 0x75FF -> decodeNum(bf, 8, DEC_HF4, POS_HF4)
            avrPlc > 0x5DFF -> decodeNum(bf, 6, DEC_HF3, POS_HF3)
            avrPlc > 0x35FF -> decodeNum(bf, 5, DEC_HF2, POS_HF2)
            avrPlc > 0x0DFF -> decodeNum(bf, 5, DEC_HF1, POS_HF1)
            else -> decodeNum(bf, 4, DEC_HF0, POS_HF0)
        } and 0xFF

        if (stMode) {
            if (bytePlace == 0 && bf > 0xFFF) {
                bytePlace = 0x100
            }
            if (--bytePlace == -1) {
                val bit = bitReader.readBits(1)
                if (bit == 1) {
                    numHuf = 0
                    stMode = false
                    return
                } else {
                    val len = if (bitReader.readBits(1) == 1) 4 else 3
                    val distHigh = decodeNum(bitReader.peek16Padded(16) and 0xFFFF, 5, DEC_HF2, POS_HF2)
                    val dist = (distHigh shl 5) or bitReader.readBits(5)
                    oldCopyString(dist, len)
                    return
                }
            }
        } else if (numHuf++ >= 16 && flagCnt == 0) {
            stMode = true
        }

        avrPlc += bytePlace
        avrPlc -= avrPlc ushr 8
        nhfb += 16
        if (nhfb > 0xFF) {
            nhfb = 0x90
            nlzb = nlzb ushr 1
        }

        window.writeByte(chSet[bytePlace] ushr 8)

        var upperByte: Int
        var lowerByte: Int
        while (true) {
            upperByte = chSet[bytePlace]
            lowerByte = nToPl[upperByte and 0xFF]++
            upperByte++
            if ((upperByte and 0xFF) > 0xA1) {
                corrHuff(chSet, nToPl)
            } else {
                break
            }
        }

        chSet[bytePlace] = chSet[lowerByte]
        chSet[lowerByte] = upperByte
    }
}
