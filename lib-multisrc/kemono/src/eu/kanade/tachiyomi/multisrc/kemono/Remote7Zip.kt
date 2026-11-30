package eu.kanade.tachiyomi.multisrc.kemono

import android.os.SystemClock
import eu.kanade.tachiyomi.multisrc.kemono.Kemono.Companion.NO_STORE_CACHE_CONTROL
import keiyoushi.zip.range
import okhttp3.Call
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID.randomUUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.withLock

internal const val DEFAULT_MAX_DICTIONARY_SIZE = 64L * 1024L * 1024L
private const val MAX_HEADER_SIZE = 64L * 1024L * 1024L
private const val MAX_IMAGE_BYTES = 100L * 1024L * 1024L
private const val SMALL_ARCHIVE_INLINE_LIMIT = 64L * 1024L
private const val DEFAULT_MAX_DISK_CACHE_BYTES = 400L * 1024L * 1024L
private const val SOLID_LOOKBEHIND_CACHE_WINDOW = 6

internal class SevenZipCancelSignal(
    private val isExternalCanceled: () -> Boolean = { false },
) {
    @Volatile
    private var canceled = false

    @Volatile
    private var activeCall: Call? = null

    val isCanceled: Boolean
        get() = canceled || isExternalCanceled()

    fun cancel() {
        canceled = true
        activeCall?.cancel()
    }

    fun attachCall(call: Call) {
        activeCall = call
        if (isCanceled) call.cancel()
    }

    fun detachCall(call: Call) {
        if (activeCall === call) activeCall = null
    }

    fun checkCanceled() {
        if (isCanceled) throw IOException("Canceled")
    }
}

private class SevenZipBufferReader(
    private val data: ByteArray,
    private var pos: Int = 0,
    private val limit: Int = data.size,
) {
    fun skip(count: Int) {
        require(count >= 0 && pos + count <= limit) {
            "7z header skip out of bounds: pos=$pos, skip=$count, limit=$limit"
        }
        pos += count
    }

    fun slice(length: Int): SevenZipBufferReader {
        require(length >= 0 && pos + length <= limit) {
            "7z header slice out of bounds: pos=$pos, len=$length, limit=$limit"
        }
        val sub = SevenZipBufferReader(data, pos, pos + length)
        pos += length
        return sub
    }

    fun readUnsignedByte(): Int {
        if (pos >= limit) throw EOFException("Unexpected EOF in 7z header at offset $pos")
        return data[pos++].toInt() and 0xFF
    }

    fun readBytes(length: Int): ByteArray {
        if (length == 0) return ByteArray(0)
        require(length >= 0 && pos + length <= limit) {
            "Unexpected EOF reading $length bytes in 7z header (remaining=${limit - pos})"
        }
        val out = data.copyOfRange(pos, pos + length)
        pos += length
        return out
    }

    fun readInt32LE(): Int {
        require(pos + 4 <= limit) { "Unexpected EOF reading UInt32 in 7z header" }
        val v = (data[pos].toInt() and 0xFF) or
            ((data[pos + 1].toInt() and 0xFF) shl 8) or
            ((data[pos + 2].toInt() and 0xFF) shl 16) or
            ((data[pos + 3].toInt() and 0xFF) shl 24)
        pos += 4
        return v
    }

    // SzReadNumber (C/7zArcIn.c)
    fun readUint64(): Long {
        val firstByte = readUnsignedByte()
        var mask = 0x80
        var value = 0L
        for (i in 0 until 8) {
            if ((firstByte and mask) == 0) {
                val highPart = (firstByte and (mask - 1)).toLong()
                return value or (highPart shl (8 * i))
            }
            value = value or (readUnsignedByte().toLong() shl (8 * i))
            mask = mask ushr 1
        }
        return value
    }

    fun readCheckedInt(context: String): Int {
        val v = readUint64()
        require(v in 0L..Int.MAX_VALUE.toLong()) { "7z $context exceeds Int.MAX_VALUE: $v" }
        return v.toInt()
    }

    // SzReadBoolVector (C/7zArcIn.c)
    fun readBoolVector(count: Int): BooleanArray {
        val out = BooleanArray(count)
        var mask = 0
        var current = 0
        for (i in 0 until count) {
            if (mask == 0) {
                current = readUnsignedByte()
                mask = 0x80
            }
            out[i] = (current and mask) != 0
            mask = mask ushr 1
        }
        return out
    }

    // SzReadBoolVector2 (C/7zArcIn.c)
    fun readBoolVector2(count: Int): BooleanArray {
        val allDefined = readUnsignedByte()
        return if (allDefined != 0) BooleanArray(count) { true } else readBoolVector(count)
    }

    fun readUtf16LeNullTerminated(): String {
        val start = pos
        while (pos + 1 < limit) {
            val lo = data[pos].toInt() and 0xFF
            val hi = data[pos + 1].toInt() and 0xFF
            pos += 2
            if (lo == 0 && hi == 0) {
                return String(data, start, (pos - 2) - start, Charsets.UTF_16LE)
            }
        }
        throw EOFException("Unterminated UTF-16LE filename in 7z NAME property")
    }
}

private class BoundedInputStream(
    private val delegate: InputStream,
    private val maxBytes: Long,
    private val closeDelegate: Boolean = true,
) : InputStream() {
    var bytesRead: Long = 0L
        private set

    override fun read(): Int {
        if (bytesRead >= maxBytes) return -1
        val b = delegate.read()
        if (b >= 0) bytesRead++
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val rem = maxBytes - bytesRead
        if (rem <= 0L) return -1
        val toRead = minOf(len.toLong(), rem).toInt()
        val n = delegate.read(b, off, toRead)
        if (n > 0) bytesRead += n
        return n
    }

    fun drainRemaining() {
        val skipBuf = ByteArray(4096)
        while (bytesRead < maxBytes) {
            val toRead = minOf(maxBytes - bytesRead, skipBuf.size.toLong()).toInt()
            val n = delegate.read(skipBuf, 0, toRead)
            if (n <= 0) break
            bytesRead += n
        }
    }

    override fun close() {
        if (closeDelegate) delegate.close()
    }
}

private fun readExactStream(input: InputStream, length: Int): ByteArray {
    if (length == 0) return ByteArray(0)
    val out = ByteArray(length)
    var off = 0
    while (off < length) {
        val n = input.read(out, off, length - off)
        if (n <= 0) throw EOFException("Unexpected EOF (wanted $length bytes, got $off)")
        off += n
    }
    return out
}

private fun unsignedLessThan(a: Int, b: Int): Boolean = (a xor Int.MIN_VALUE) < (b xor Int.MIN_VALUE)

private class LzmaWindow(
    requestedDictSize: Int,
    maxDictionarySize: Long = DEFAULT_MAX_DICTIONARY_SIZE,
) {
    val size: Int
    private val buf: ByteArray
    private var pos: Int = 0
    private var streamPos: Int = 0
    var totalProduced: Long = 0L
        private set

    init {
        val clamped = maxOf(requestedDictSize, 4096)
        require(clamped.toLong() <= maxDictionarySize) {
            "Requested LZMA dictionary size ($clamped bytes) exceeds maxDictionarySize ($maxDictionarySize bytes)"
        }
        size = clamped
        buf = ByteArray(size)
    }

    fun reset() {
        pos = 0
        streamPos = 0
        totalProduced = 0L
    }

    fun getByte(distanceZeroBased: Int): Int {
        var idx = pos - distanceZeroBased - 1
        if (idx < 0) idx += size
        return buf[idx].toInt() and 0xFF
    }

    fun putByte(b: Int) {
        buf[pos++] = b.toByte()
        totalProduced++
        if (pos >= size) pos = 0
    }

    fun copyBlock(distanceZeroBased: Int, length: Int) {
        require(distanceZeroBased in 0 until size && distanceZeroBased.toLong() < totalProduced) {
            "Invalid LZMA match distance (${distanceZeroBased + 1}) for decoded history ($totalProduced) / dict ($size)"
        }
        var srcIdx = pos - distanceZeroBased - 1
        if (srcIdx < 0) srcIdx += size
        repeat(length) {
            buf[pos++] = buf[srcIdx++]
            totalProduced++
            if (pos >= size) pos = 0
            if (srcIdx >= size) srcIdx = 0
        }
    }

    fun writeUncompressedFrom(input: InputStream, length: Int) {
        var rem = length
        while (rem > 0) {
            val chunk = minOf(rem, size - pos)
            var off = 0
            while (off < chunk) {
                val n = input.read(buf, pos + off, chunk - off)
                if (n <= 0) throw EOFException("Unexpected EOF in uncompressed LZMA2 chunk")
                off += n
            }
            pos += chunk
            totalProduced += chunk
            if (pos >= size) pos = 0
            rem -= chunk
        }
    }

    fun availableToDrain(): Int {
        val avail = pos - streamPos
        return if (avail >= 0) avail else (size - streamPos) + pos
    }

    fun drainTo(dst: ByteArray, dstOff: Int, maxLen: Int): Int {
        if (maxLen <= 0 || streamPos == pos) return 0
        val end = if (pos > streamPos) pos else size
        val toCopy = minOf(maxLen, end - streamPos)
        System.arraycopy(buf, streamPos, dst, dstOff, toCopy)
        streamPos += toCopy
        if (streamPos >= size) streamPos = 0
        return toCopy
    }
}

private class LzmaRangeDecoder {
    companion object {
        const val NUM_BIT_MODEL_TOTAL_BITS = 11
        const val BIT_MODEL_TOTAL = 1 shl NUM_BIT_MODEL_TOTAL_BITS
        const val NUM_MOVE_BITS = 5

        fun initBitModels(probs: ShortArray) {
            probs.fill((BIT_MODEL_TOTAL ushr 1).toShort())
        }
    }

    private var input: InputStream? = null
    private val inBuf = ByteArray(16384)
    private var inPos = 0
    private var inLimit = 0
    private var range: Int = -1
    private var code: Int = 0

    private fun nextByte(): Int {
        if (inPos >= inLimit) {
            val stream = input ?: throw EOFException("LZMA range decoder not initialized")
            inLimit = stream.read(inBuf, 0, inBuf.size)
            inPos = 0
            if (inLimit <= 0) throw EOFException("Unexpected EOF in LZMA range decoder")
        }
        return inBuf[inPos++].toInt() and 0xFF
    }

    fun init(stream: InputStream) {
        input = stream
        inPos = 0
        inLimit = 0
        val lead = nextByte()
        require(lead == 0) { "Corrupt LZMA range stream: expected leading 0x00 byte, got 0x${lead.toString(16)}" }
        var c = 0
        repeat(4) {
            c = (c shl 8) or nextByte()
        }
        code = c
        range = -1
    }

    private fun normalize() {
        if ((range ushr 24) == 0) {
            range = range shl 8
            code = (code shl 8) or nextByte()
        }
    }

    fun decodeBit(probs: ShortArray, index: Int): Int {
        val prob = probs[index].toInt() and 0xFFFF
        val bound = (range ushr NUM_BIT_MODEL_TOTAL_BITS) * prob
        return if (unsignedLessThan(code, bound)) {
            range = bound
            probs[index] = (prob + ((BIT_MODEL_TOTAL - prob) ushr NUM_MOVE_BITS)).toShort()
            normalize()
            0
        } else {
            range -= bound
            code -= bound
            probs[index] = (prob - (prob ushr NUM_MOVE_BITS)).toShort()
            normalize()
            1
        }
    }

    fun decodeDirectBits(numBits: Int): Int {
        var res = 0
        repeat(numBits) {
            range = range ushr 1
            val t = (code - range) ushr 31
            code -= range and (t - 1)
            res = (res shl 1) or (1 - t)
            normalize()
        }
        return res
    }
}

private class LzmaBitTreeDecoder(private val numBits: Int) {
    private val probs = ShortArray(1 shl numBits)

    fun init() = LzmaRangeDecoder.initBitModels(probs)

    fun decode(rc: LzmaRangeDecoder): Int {
        var m = 1
        repeat(numBits) {
            m = (m shl 1) + rc.decodeBit(probs, m)
        }
        return m - (1 shl numBits)
    }

    fun reverseDecode(rc: LzmaRangeDecoder): Int {
        var m = 1
        var symbol = 0
        for (bitIdx in 0 until numBits) {
            val bit = rc.decodeBit(probs, m)
            m = (m shl 1) + bit
            symbol = symbol or (bit shl bitIdx)
        }
        return symbol
    }

    companion object {
        fun reverseDecode(probs: ShortArray, startIndex: Int, rc: LzmaRangeDecoder, numBits: Int): Int {
            var m = 1
            var symbol = 0
            for (bitIdx in 0 until numBits) {
                val bit = rc.decodeBit(probs, startIndex + m)
                m = (m shl 1) + bit
                symbol = symbol or (bit shl bitIdx)
            }
            return symbol
        }
    }
}

private class LzmaLenDecoder {
    private val choice = ShortArray(2)
    private val lowCoder = Array(16) { LzmaBitTreeDecoder(3) }
    private val midCoder = Array(16) { LzmaBitTreeDecoder(3) }
    private val highCoder = LzmaBitTreeDecoder(8)

    fun init() {
        LzmaRangeDecoder.initBitModels(choice)
        for (i in 0 until 16) {
            lowCoder[i].init()
            midCoder[i].init()
        }
        highCoder.init()
    }

    fun decode(rc: LzmaRangeDecoder, posState: Int): Int {
        if (rc.decodeBit(choice, 0) == 0) return lowCoder[posState].decode(rc)
        if (rc.decodeBit(choice, 1) == 0) return 8 + midCoder[posState].decode(rc)
        return 16 + highCoder.decode(rc)
    }
}

private class LzmaLiteralDecoder {
    private var numPrevBits = 0
    private var numPosBits = 0
    private var posMask = 0
    private var subCoders = emptyArray<ShortArray>()

    fun configure(lc: Int, lp: Int) {
        require(lc in 0..8 && lp in 0..4) { "Invalid LZMA literal parameters: lc=$lc, lp=$lp" }
        val total = 1 shl (lc + lp)
        if (subCoders.size != total) {
            subCoders = Array(total) { ShortArray(0x300) }
        }
        numPrevBits = lc
        numPosBits = lp
        posMask = (1 shl lp) - 1
    }

    fun init() {
        for (coder in subCoders) LzmaRangeDecoder.initBitModels(coder)
    }

    private fun getSubCoder(pos: Long, prevByte: Int): ShortArray {
        val idx = ((pos.toInt() and posMask) shl numPrevBits) + ((prevByte and 0xFF) ushr (8 - numPrevBits))
        return subCoders[idx]
    }

    fun decodeNormal(rc: LzmaRangeDecoder, pos: Long, prevByte: Int): Int {
        val probs = getSubCoder(pos, prevByte)
        var symbol = 1
        do {
            symbol = (symbol shl 1) or rc.decodeBit(probs, symbol)
        } while (symbol < 0x100)
        return symbol and 0xFF
    }

    fun decodeWithMatchByte(rc: LzmaRangeDecoder, pos: Long, prevByte: Int, matchByte: Int): Int {
        val probs = getSubCoder(pos, prevByte)
        var symbol = 1
        var mb = matchByte
        do {
            val matchBit = (mb ushr 7) and 1
            mb = mb shl 1
            val bit = rc.decodeBit(probs, ((1 + matchBit) shl 8) + symbol)
            symbol = (symbol shl 1) or bit
            if (matchBit != bit) {
                while (symbol < 0x100) {
                    symbol = (symbol shl 1) or rc.decodeBit(probs, symbol)
                }
                break
            }
        } while (symbol < 0x100)
        return symbol and 0xFF
    }
}

private class LzmaDecoder(
    dictSize: Int,
    maxDictionarySize: Long = DEFAULT_MAX_DICTIONARY_SIZE,
) {
    companion object {
        private const val NUM_STATES = 12
        private const val NUM_POS_STATES_BITS_MAX = 4
        private const val START_POS_MODEL_INDEX = 4
        private const val END_POS_MODEL_INDEX = 14
        private const val NUM_FULL_DISTANCES = 1 shl (END_POS_MODEL_INDEX / 2)
        private const val MATCH_MIN_LEN = 2

        private fun stateUpdateChar(s: Int): Int = if (s < 4) {
            0
        } else if (s < 10) {
            s - 3
        } else {
            s - 6
        }
        private fun stateUpdateMatch(s: Int): Int = if (s < 7) 7 else 10
        private fun stateUpdateRep(s: Int): Int = if (s < 7) 8 else 11
        private fun stateUpdateShortRep(s: Int): Int = if (s < 7) 9 else 11
        private fun stateIsChar(s: Int): Boolean = s < 7
        private fun lenToPosState(len: Int): Int = (len - MATCH_MIN_LEN).coerceAtMost(3)
    }

    val window = LzmaWindow(dictSize, maxDictionarySize)
    private val rc = LzmaRangeDecoder()

    private val isMatch = ShortArray(NUM_STATES shl NUM_POS_STATES_BITS_MAX)
    private val isRep = ShortArray(NUM_STATES)
    private val isRepG0 = ShortArray(NUM_STATES)
    private val isRepG1 = ShortArray(NUM_STATES)
    private val isRepG2 = ShortArray(NUM_STATES)
    private val isRep0Long = ShortArray(NUM_STATES shl NUM_POS_STATES_BITS_MAX)

    private val posSlotDecoder = Array(4) { LzmaBitTreeDecoder(6) }
    private val posDecoders = ShortArray(NUM_FULL_DISTANCES - END_POS_MODEL_INDEX)
    private val posAlignDecoder = LzmaBitTreeDecoder(4)

    private val lenDecoder = LzmaLenDecoder()
    private val repLenDecoder = LzmaLenDecoder()
    private val literalDecoder = LzmaLiteralDecoder()

    private var posStateMask = 0
    private var state = 0
    private var rep0 = 0
    private var rep1 = 0
    private var rep2 = 0
    private var rep3 = 0

    fun setProperties(lc: Int, lp: Int, pb: Int) {
        require(pb in 0..4) { "Invalid LZMA pb parameter: $pb" }
        posStateMask = (1 shl pb) - 1
        literalDecoder.configure(lc, lp)
    }

    fun setPropertiesByte(propByte: Int) {
        val d = propByte and 0xFF
        require(d < 9 * 5 * 5) { "Invalid LZMA properties byte: $d" }
        val lc = d % 9
        val rem = d / 9
        setProperties(lc, rem % 5, rem / 5)
    }

    fun resetState() {
        state = 0
        rep0 = 0
        rep1 = 0
        rep2 = 0
        rep3 = 0
        LzmaRangeDecoder.initBitModels(isMatch)
        LzmaRangeDecoder.initBitModels(isRep)
        LzmaRangeDecoder.initBitModels(isRepG0)
        LzmaRangeDecoder.initBitModels(isRepG1)
        LzmaRangeDecoder.initBitModels(isRepG2)
        LzmaRangeDecoder.initBitModels(isRep0Long)
        LzmaRangeDecoder.initBitModels(posDecoders)
        for (i in 0 until 4) posSlotDecoder[i].init()
        posAlignDecoder.init()
        lenDecoder.init()
        repLenDecoder.init()
        literalDecoder.init()
    }

    fun resetDictionary() = window.reset()

    fun initRangeDecoder(stream: InputStream) = rc.init(stream)

    // LzmaDec_DecodeReal (C/LzmaDec.c)
    fun decodeUntil(targetTotalProduced: Long): Boolean {
        while (targetTotalProduced < 0L || window.totalProduced < targetTotalProduced) {
            val nowPos = window.totalProduced
            val posState = nowPos.toInt() and posStateMask

            if (rc.decodeBit(isMatch, (state shl NUM_POS_STATES_BITS_MAX) + posState) == 0) {
                val prevByte = if (nowPos == 0L) 0 else window.getByte(0)
                val lit = if (stateIsChar(state)) {
                    literalDecoder.decodeNormal(rc, nowPos, prevByte)
                } else {
                    literalDecoder.decodeWithMatchByte(rc, nowPos, prevByte, window.getByte(rep0))
                }
                window.putByte(lit)
                state = stateUpdateChar(state)
            } else {
                var len: Int
                if (rc.decodeBit(isRep, state) == 1) {
                    len = 0
                    if (rc.decodeBit(isRepG0, state) == 0) {
                        if (rc.decodeBit(isRep0Long, (state shl NUM_POS_STATES_BITS_MAX) + posState) == 0) {
                            state = stateUpdateShortRep(state)
                            len = 1
                        }
                    } else {
                        val distance: Int
                        if (rc.decodeBit(isRepG1, state) == 0) {
                            distance = rep1
                        } else {
                            if (rc.decodeBit(isRepG2, state) == 0) {
                                distance = rep2
                            } else {
                                distance = rep3
                                rep3 = rep2
                            }
                            rep2 = rep1
                        }
                        rep1 = rep0
                        rep0 = distance
                    }
                    if (len == 0) {
                        len = repLenDecoder.decode(rc, posState) + MATCH_MIN_LEN
                        state = stateUpdateRep(state)
                    }
                } else {
                    rep3 = rep2
                    rep2 = rep1
                    rep1 = rep0
                    len = MATCH_MIN_LEN + lenDecoder.decode(rc, posState)
                    state = stateUpdateMatch(state)

                    val posSlot = posSlotDecoder[lenToPosState(len)].decode(rc)
                    if (posSlot >= START_POS_MODEL_INDEX) {
                        val numDirectBits = (posSlot shr 1) - 1
                        rep0 = (2 or (posSlot and 1)) shl numDirectBits
                        if (posSlot < END_POS_MODEL_INDEX) {
                            rep0 += LzmaBitTreeDecoder.reverseDecode(
                                posDecoders,
                                rep0 - posSlot - 1,
                                rc,
                                numDirectBits,
                            )
                        } else {
                            rep0 += rc.decodeDirectBits(numDirectBits - 4) shl 4
                            rep0 += posAlignDecoder.reverseDecode(rc)
                            if (rep0 < 0) {
                                if (rep0 == -1) return false // EOS marker
                                throw IllegalStateException("Corrupt LZMA negative match distance: $rep0")
                            }
                        }
                    } else {
                        rep0 = posSlot
                    }
                }
                window.copyBlock(rep0, len)
            }
        }
        return true
    }
}

private class LzmaInputStream(
    private val packedInput: InputStream,
    properties: ByteArray,
    private val unpackedSize: Long,
    maxDictionarySize: Long = DEFAULT_MAX_DICTIONARY_SIZE,
) : InputStream() {
    private val decoder: LzmaDecoder
    private val maxStep: Long
    private var initialized = false
    private var finished = false

    init {
        require(properties.size == 5) { "Invalid LZMA properties length: ${properties.size} (expected 5)" }
        val rawDictUnsigned =
            ByteBuffer.wrap(properties, 1, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
        val boundedByOutput = if (unpackedSize in 0L until rawDictUnsigned) {
            maxOf(unpackedSize, 4096L)
        } else {
            rawDictUnsigned
        }
        val effectiveDict = boundedByOutput
            .coerceAtMost(maxDictionarySize)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
        decoder = LzmaDecoder(effectiveDict, maxDictionarySize).apply {
            setPropertiesByte(properties[0].toInt() and 0xFF)
            resetState()
            resetDictionary()
        }
        // Leave >= 512 bytes headroom so a max-length (273-byte) match cannot wrap past undrained bytes
        maxStep = minOf(65536L, (decoder.window.size - 512).toLong())
    }

    override fun read(): Int {
        val b = ByteArray(1)
        val n = read(b, 0, 1)
        return if (n <= 0) -1 else b[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (unpackedSize == 0L) return -1

        if (!initialized) {
            decoder.initRangeDecoder(packedInput)
            initialized = true
        }

        while (decoder.window.availableToDrain() == 0 && !finished) {
            if (unpackedSize >= 0L && decoder.window.totalProduced >= unpackedSize) {
                finished = true
                break
            }
            val stepTarget = if (unpackedSize >= 0L) {
                minOf(unpackedSize, decoder.window.totalProduced + maxStep)
            } else {
                decoder.window.totalProduced + maxStep
            }
            val active = decoder.decodeUntil(stepTarget)
            if (!active || (unpackedSize >= 0L && decoder.window.totalProduced >= unpackedSize)) {
                finished = true
            }
        }

        val drained = decoder.window.drainTo(b, off, len)
        return if (drained > 0) drained else -1
    }

    override fun close() = packedInput.close()
}

// Lzma2Dec (1:1 with C/Lzma2Dec.c)
private class Lzma2InputStream(
    private val packedInput: InputStream,
    properties: ByteArray,
    unpackedSize: Long = -1L,
    maxDictionarySize: Long = DEFAULT_MAX_DICTIONARY_SIZE,
) : InputStream() {
    companion object {
        fun parseDictionarySize(propByte: Int): Long {
            val p = propByte and 0xFF
            require(p <= 40) { "Invalid LZMA2 property byte: $p" }
            return if (p == 40) 0xFFFFFFFFL else ((2L or (p and 1).toLong()) shl (p / 2 + 11))
        }
    }

    private val decoder: LzmaDecoder
    private val maxStep: Int
    private var endReached = false
    private var needInitDictionary = true
    private var needInitState = true
    private var needInitProps = true

    private var activeChunkCompressed = false
    private var uncompressedRemaining = 0
    private var compressedChunkTargetPos = -1L
    private var compressedChunkSlice: BoundedInputStream? = null
    private var compressedChunkPackedLen = 0

    init {
        require(properties.size == 1) { "Invalid LZMA2 properties length: ${properties.size} (expected 1)" }
        val dictSizeLong = parseDictionarySize(properties[0].toInt() and 0xFF)
        val boundedByOutput = if (unpackedSize in 0L until dictSizeLong) {
            maxOf(unpackedSize, 4096L)
        } else {
            dictSizeLong
        }
        val clampedDict = boundedByOutput
            .coerceAtMost(maxDictionarySize)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
        decoder = LzmaDecoder(clampedDict, maxDictionarySize)
        maxStep = minOf(65536, decoder.window.size - 512)
    }

    private fun readU16BE(): Int {
        val hi = packedInput.read()
        val lo = packedInput.read()
        if (hi < 0 || lo < 0) throw EOFException("Unexpected EOF in LZMA2 chunk header")
        return (hi shl 8) or lo
    }

    private fun startNextChunk() {
        val ctrl = packedInput.read()
        if (ctrl < 0) throw EOFException("Unexpected EOF reading LZMA2 control byte")

        if (ctrl == 0x00) {
            endReached = true
            return
        }

        if ((ctrl and 0x80) == 0) {
            require(ctrl == 0x01 || ctrl == 0x02) { "Corrupt LZMA2 uncompressed control byte: 0x${ctrl.toString(16)}" }
            if (ctrl == 0x01) {
                decoder.resetDictionary()
                needInitDictionary = false
                needInitState = true
            } else {
                require(!needInitDictionary) { "LZMA2 stream missing initial dictionary reset" }
            }
            activeChunkCompressed = false
            uncompressedRemaining = readU16BE() + 1
            return
        }

        val resetMode = (ctrl ushr 5) and 0x03
        val unpackedLen = (((ctrl and 0x1F) shl 16) or readU16BE()) + 1
        val packedLen = readU16BE() + 1

        if (resetMode == 3) {
            decoder.resetDictionary()
            needInitDictionary = false
        } else {
            require(!needInitDictionary) { "LZMA2 compressed chunk missing initial dictionary reset" }
        }

        if (resetMode >= 2) {
            val propByte = packedInput.read()
            if (propByte < 0) throw EOFException("Unexpected EOF reading LZMA2 LZMA properties byte")
            decoder.setPropertiesByte(propByte)
            needInitProps = false
        } else {
            require(!needInitProps) { "LZMA2 compressed chunk missing initial LZMA properties" }
        }

        if (resetMode >= 1) {
            decoder.resetState()
            needInitState = false
        } else {
            require(!needInitState) { "LZMA2 compressed chunk missing initial state reset" }
        }

        val chunkSlice = BoundedInputStream(packedInput, packedLen.toLong(), closeDelegate = false)
        decoder.initRangeDecoder(chunkSlice)
        activeChunkCompressed = true
        compressedChunkSlice = chunkSlice
        compressedChunkPackedLen = packedLen
        compressedChunkTargetPos = decoder.window.totalProduced + unpackedLen.toLong()
    }

    private fun decodeStep() {
        if (!activeChunkCompressed && uncompressedRemaining == 0) {
            startNextChunk()
            if (endReached) return
        }

        if (!activeChunkCompressed) {
            val step = minOf(uncompressedRemaining, maxStep)
            decoder.window.writeUncompressedFrom(packedInput, step)
            uncompressedRemaining -= step
            return
        }

        val stepTarget = minOf(compressedChunkTargetPos, decoder.window.totalProduced + maxStep.toLong())
        val active = decoder.decodeUntil(stepTarget)
        require(active) { "Unexpected LZMA end-of-stream marker inside LZMA2 chunk" }

        if (decoder.window.totalProduced >= compressedChunkTargetPos) {
            require(decoder.window.totalProduced == compressedChunkTargetPos) {
                "LZMA2 chunk unpacked size mismatch: expected $compressedChunkTargetPos, got ${decoder.window.totalProduced}"
            }
            val slice = requireNotNull(compressedChunkSlice)
            slice.drainRemaining()
            require(slice.bytesRead == compressedChunkPackedLen.toLong()) {
                "Truncated LZMA2 compressed chunk (expected $compressedChunkPackedLen bytes, got ${slice.bytesRead})"
            }
            compressedChunkSlice = null
            compressedChunkTargetPos = -1L
            activeChunkCompressed = false
        }
    }

    override fun read(): Int {
        val b = ByteArray(1)
        val n = read(b, 0, 1)
        return if (n <= 0) -1 else b[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (decoder.window.availableToDrain() == 0 && !endReached) {
            decodeStep()
        }
        val drained = decoder.window.drainTo(b, off, len)
        return if (drained > 0) drained else -1
    }

    override fun close() = packedInput.close()
}

private class BZip2InputStream(private val input: InputStream) : InputStream() {
    companion object {
        private const val MAX_ALPHA_SIZE = 258
        private const val MAX_CODE_LEN = 23
        private const val RUNA = 0
        private const val RUNB = 1
        private const val N_GROUPS = 6
        private const val G_SIZE = 50
        private const val MAX_SELECTORS = 18002
    }

    private var bitBuf = 0
    private var bitsLeft = 0
    private var headerRead = false
    private var streamEnded = false
    private var maxBlockSize = 0

    private var tt = IntArray(0)
    private var origPtr = 0
    private var nBlock = 0
    private var tPos = 0
    private var nBlockUsed = 0
    private var rlePrevByte = -1
    private var rleRepeatCount = 0
    private var rlePendingCount = 0

    private fun readBits(n: Int): Int {
        while (bitsLeft < n) {
            val b = input.read()
            if (b < 0) throw EOFException("Unexpected EOF in BZip2 bitstream")
            bitBuf = (bitBuf shl 8) or b
            bitsLeft += 8
        }
        bitsLeft -= n
        val res = (bitBuf ushr bitsLeft) and ((1 shl n) - 1)
        bitBuf = bitBuf and ((1 shl bitsLeft) - 1)
        return res
    }

    private fun initStream() {
        val b0 = input.read()
        val b1 = input.read()
        val b2 = input.read()
        val b3 = input.read()
        if (b0 < 0 || b1 < 0 || b2 < 0 || b3 < 0) throw EOFException("Truncated BZip2 stream header")
        require(b0 == 'B'.code && b1 == 'Z'.code && b2 == 'h'.code && b3 in '1'.code..'9'.code) {
            "Invalid BZip2 stream magic"
        }
        maxBlockSize = (b3 - '0'.code) * 100_000
        tt = IntArray(maxBlockSize)
        headerRead = true
    }

    private fun loadNextBlock(): Boolean {
        var magic = 0L
        repeat(6) {
            magic = (magic shl 8) or readBits(8).toLong()
        }
        if (magic == 0x177245385090L) {
            readBits(32)
            streamEnded = true
            return false
        }
        require(magic == 0x314159265359L) { "Corrupt BZip2 block magic: 0x${magic.toString(16)}" }

        readBits(32)
        require(readBits(1) == 0) { "Randomized BZip2 blocks are obsolete and unsupported" }
        origPtr = readBits(24)

        val inUse16 = readBits(16)
        val seqToUnseq = IntArray(256)
        var nInUse = 0
        for (i in 0 until 16) {
            if ((inUse16 and (1 shl (15 - i))) != 0) {
                val mask = readBits(16)
                for (j in 0 until 16) {
                    if ((mask and (1 shl (15 - j))) != 0) {
                        seqToUnseq[nInUse++] = i * 16 + j
                    }
                }
            }
        }
        require(nInUse > 0) { "Empty BZip2 symbol alphabet" }
        val alphaSize = nInUse + 2
        val eob = nInUse + 1

        val nGroups = readBits(3)
        val nSelectors = readBits(15)
        require(nGroups in 2..N_GROUPS && nSelectors in 1..MAX_SELECTORS) {
            "Invalid BZip2 groups ($nGroups) or selectors ($nSelectors)"
        }

        val selectorMtf = IntArray(nSelectors)
        for (i in 0 until nSelectors) {
            var j = 0
            while (readBits(1) == 1) {
                j++
                require(j < nGroups) { "Corrupt BZip2 selector MTF value" }
            }
            selectorMtf[i] = j
        }

        val pos = IntArray(N_GROUPS) { it }
        val selector = IntArray(nSelectors)
        for (i in 0 until nSelectors) {
            val v = selectorMtf[i]
            val tmp = pos[v]
            for (k in v downTo 1) pos[k] = pos[k - 1]
            pos[0] = tmp
            selector[i] = tmp
        }

        val len = Array(N_GROUPS) { IntArray(MAX_ALPHA_SIZE) }
        val limit = Array(N_GROUPS) { IntArray(MAX_CODE_LEN + 2) }
        val base = Array(N_GROUPS) { IntArray(MAX_CODE_LEN + 2) }
        val perm = Array(N_GROUPS) { IntArray(MAX_ALPHA_SIZE) }
        val minLens = IntArray(N_GROUPS)

        for (t in 0 until nGroups) {
            var curr = readBits(5)
            for (i in 0 until alphaSize) {
                while (readBits(1) == 1) {
                    curr += if (readBits(1) == 0) 1 else -1
                }
                require(curr in 1..20) { "Invalid BZip2 Huffman code length: $curr" }
                len[t][i] = curr
            }

            var minL = 23
            var maxL = 0
            for (i in 0 until alphaSize) {
                if (len[t][i] > maxL) maxL = len[t][i]
                if (len[t][i] < minL) minL = len[t][i]
            }
            minLens[t] = minL

            var pp = 0
            for (i in minL..maxL) {
                for (j in 0 until alphaSize) {
                    if (len[t][j] == i) perm[t][pp++] = j
                }
            }
            for (i in 0 until alphaSize) base[t][len[t][i] + 1]++
            for (i in 1 until MAX_CODE_LEN + 2) base[t][i] += base[t][i - 1]

            var vec = 0
            for (i in minL..maxL) {
                vec += base[t][i + 1] - base[t][i]
                limit[t][i] = vec - 1
                vec = vec shl 1
            }
            for (i in (minL + 1)..maxL) {
                base[t][i] = ((limit[t][i - 1] + 1) shl 1) - base[t][i]
            }
        }

        val yy = IntArray(256) { it }
        val unzftab = IntArray(256)
        var groupNo = -1
        var groupPos = 0

        fun getMtfVal(): Int {
            if (groupPos == 0) {
                groupNo++
                require(groupNo < nSelectors) { "BZip2 selector index overflow" }
                groupPos = G_SIZE
            }
            groupPos--
            val zt = selector[groupNo]
            var zn = minLens[zt]
            var zvec = readBits(zn)
            while (zvec > limit[zt][zn]) {
                zn++
                require(zn <= MAX_CODE_LEN) { "BZip2 Huffman code exceeded max length" }
                zvec = (zvec shl 1) or readBits(1)
            }
            return perm[zt][zvec - base[zt][zn]]
        }

        var nextSym = getMtfVal()
        var nblockLocal = 0
        while (nextSym != eob) {
            if (nextSym == RUNA || nextSym == RUNB) {
                var es = -1
                var n = 1
                do {
                    es += if (nextSym == RUNA) n else 2 * n
                    n = n shl 1
                    nextSym = getMtfVal()
                } while (nextSym == RUNA || nextSym == RUNB)
                es++
                val uc = seqToUnseq[yy[0]]
                unzftab[uc] += es
                require(nblockLocal + es <= maxBlockSize) { "BZip2 block overflow" }
                repeat(es) {
                    tt[nblockLocal++] = uc
                }
            } else {
                require(nblockLocal < maxBlockSize) { "BZip2 block overflow" }
                val tmp = yy[nextSym - 1]
                val uc = seqToUnseq[tmp]
                unzftab[uc]++
                tt[nblockLocal++] = uc
                for (j in (nextSym - 1) downTo 1) yy[j] = yy[j - 1]
                yy[0] = tmp
                nextSym = getMtfVal()
            }
        }

        require(origPtr in 0 until nblockLocal) { "Invalid BZip2 origPtr: $origPtr (nblock=$nblockLocal)" }

        val cftab = IntArray(257)
        for (i in 1..256) cftab[i] = cftab[i - 1] + unzftab[i - 1]
        for (i in 0 until nblockLocal) {
            val uc = tt[i] and 0xFF
            tt[cftab[uc]] = tt[cftab[uc]] or (i shl 8)
            cftab[uc]++
        }

        nBlock = nblockLocal
        tPos = tt[origPtr] ushr 8
        nBlockUsed = 0
        rlePrevByte = -1
        rleRepeatCount = 0
        rlePendingCount = 0
        return true
    }

    private fun nextBwtByte(): Int {
        val k1 = tt[tPos] and 0xFF
        tPos = tt[tPos] ushr 8
        nBlockUsed++
        return k1
    }

    override fun read(): Int {
        val b = ByteArray(1)
        val n = read(b, 0, 1)
        return if (n <= 0) -1 else b[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (!headerRead) initStream()
        if (streamEnded) return -1

        var written = 0
        while (written < len) {
            if (rlePendingCount > 0) {
                b[off + written++] = rlePrevByte.toByte()
                rlePendingCount--
                continue
            }

            if (nBlockUsed >= nBlock) {
                if (!loadNextBlock()) break
                continue
            }

            val ch = nextBwtByte()
            if (rleRepeatCount > 0 && ch == rlePrevByte) {
                rleRepeatCount++
                b[off + written++] = ch.toByte()
                if (rleRepeatCount == 4) {
                    if (nBlockUsed < nBlock) {
                        rlePendingCount = nextBwtByte()
                    }
                    rleRepeatCount = 0
                }
            } else {
                rlePrevByte = ch
                rleRepeatCount = 1
                b[off + written++] = ch.toByte()
            }
        }
        return if (written > 0) written else -1
    }

    override fun close() = input.close()
}

// Delta_Decode (1:1 with C/Delta.c)
private class SevenZipDeltaFilterInputStream(
    input: InputStream,
    properties: ByteArray,
) : FilterInputStream(input) {
    private val delta: Int
    private val state = ByteArray(256)
    private var j = 0

    init {
        require(properties.size == 1) { "Invalid 7z Delta filter properties length: ${properties.size}" }
        delta = (properties[0].toInt() and 0xFF) + 1
    }

    override fun read(): Int {
        val b = ByteArray(1)
        val n = read(b, 0, 1)
        return if (n <= 0) -1 else b[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = `in`.read(b, off, len)
        if (n <= 0) return n
        for (i in 0 until n) {
            val next = ((state[j].toInt() + b[off + i].toInt()) and 0xFF).toByte()
            state[j] = next
            b[off + i] = next
            j++
            if (j == delta) j = 0
        }
        return n
    }
}

// x86_Convert (1:1 with C/Bra86.c)
private class SevenZipBcjX86InputStream(
    input: InputStream,
    startOffset: Int = 0,
) : FilterInputStream(input) {
    companion object {
        private val MASK_TO_ALLOWED_STATUS = booleanArrayOf(true, true, true, false, true, false, false, false)
        private val MASK_TO_BIT_NUMBER = intArrayOf(0, 1, 2, 2, 3, 3, 3, 3)

        private fun test86MSByte(b: Int): Boolean = ((b + 1) and 0xFE) == 0

        private fun x86ConvertDecode(data: ByteArray, size: Int, ipStart: Int, stateRef: IntArray): Int {
            var bufferPos = 0
            var prevMask = stateRef[0] and 0x7
            if (size < 5) return 0
            val ip = ipStart + 5
            var prevPosT = -1
            val limit = size - 4

            while (true) {
                var p = bufferPos
                while (p < limit && (data[p].toInt() and 0xFE) != 0xE8) {
                    p++
                }
                bufferPos = p
                if (p >= limit) break

                prevPosT = bufferPos - prevPosT
                if (prevPosT > 3) {
                    prevMask = 0
                } else {
                    prevMask = (prevMask shl (prevPosT - 1)) and 0x7
                    if (prevMask != 0) {
                        val b = data[p + 4 - MASK_TO_BIT_NUMBER[prevMask]].toInt() and 0xFF
                        if (!MASK_TO_ALLOWED_STATUS[prevMask] || test86MSByte(b)) {
                            prevPosT = bufferPos
                            prevMask = ((prevMask shl 1) and 0x7) or 1
                            bufferPos++
                            continue
                        }
                    }
                }
                prevPosT = bufferPos

                if (test86MSByte(data[p + 4].toInt() and 0xFF)) {
                    var src = ((data[p + 4].toInt() and 0xFF) shl 24) or
                        ((data[p + 3].toInt() and 0xFF) shl 16) or
                        ((data[p + 2].toInt() and 0xFF) shl 8) or
                        (data[p + 1].toInt() and 0xFF)
                    var dest: Int
                    while (true) {
                        dest = src - (ip + bufferPos)
                        if (prevMask == 0) break
                        val index = MASK_TO_BIT_NUMBER[prevMask] * 8
                        if (!test86MSByte((dest ushr (24 - index)) and 0xFF)) break
                        src = dest xor ((1 shl (32 - index)) - 1)
                    }
                    data[p + 4] = (((dest ushr 24) and 1) - 1).inv().toByte()
                    data[p + 3] = (dest ushr 16).toByte()
                    data[p + 2] = (dest ushr 8).toByte()
                    data[p + 1] = dest.toByte()
                    bufferPos += 5
                } else {
                    prevMask = ((prevMask shl 1) and 0x7) or 1
                    bufferPos++
                }
            }

            prevPosT = bufferPos - prevPosT
            stateRef[0] = if (prevPosT > 3) 0 else ((prevMask shl (prevPosT - 1)) and 0x7)
            return bufferPos
        }
    }

    private val buf = ByteArray(65536)
    private var bufOff = 0
    private var bufLen = 0
    private var readyLimit = 0
    private var eof = false
    private var ip = startOffset
    private val stateRef = intArrayOf(0)

    private fun fillAndFilter() {
        val carry = bufLen - bufOff
        if (carry > 0 && bufOff > 0) {
            System.arraycopy(buf, bufOff, buf, 0, carry)
        }
        bufOff = 0
        bufLen = carry

        while (!eof && bufLen < buf.size) {
            val n = `in`.read(buf, bufLen, buf.size - bufLen)
            if (n <= 0) {
                eof = true
                break
            }
            bufLen += n
        }

        if (bufLen == 0) return
        val processed = x86ConvertDecode(buf, bufLen, ip, stateRef)
        if (eof) {
            ip += bufLen
            readyLimit = bufLen
        } else {
            ip += processed
            readyLimit = processed
        }
    }

    override fun read(): Int {
        val b = ByteArray(1)
        val n = read(b, 0, 1)
        return if (n <= 0) -1 else b[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (bufOff >= readyLimit) {
            if (eof && bufOff >= bufLen) return -1
            fillAndFilter()
            if (bufLen == 0 || readyLimit == 0) return -1
        }
        val toCopy = minOf(len, readyLimit - bufOff)
        System.arraycopy(buf, bufOff, b, off, toCopy)
        bufOff += toCopy
        return toCopy
    }
}

// Bcj2Dec (1:1 with C/Bcj2.c)
private class SevenZipBcj2InputStream(
    private val mainStream: InputStream,
    private val callStream: InputStream,
    private val jumpStream: InputStream,
    private val rangeStream: InputStream,
) : InputStream() {
    companion object {
        private const val NUM_BIT_MODEL_TOTAL_BITS = 11
        private const val BIT_MODEL_TOTAL = 1 shl NUM_BIT_MODEL_TOTAL_BITS
        private const val NUM_MOVE_BITS = 5
    }

    private class BufferedSubStream(private val stream: InputStream, bufSize: Int = 16384) {
        private val buf = ByteArray(bufSize)
        private var pos = 0
        private var limit = 0

        fun readByte(): Int {
            if (pos >= limit) {
                limit = stream.read(buf, 0, buf.size)
                pos = 0
                if (limit <= 0) return -1
            }
            return buf[pos++].toInt() and 0xFF
        }

        fun readBigEndianInt(): Int {
            val b0 = readByte()
            val b1 = readByte()
            val b2 = readByte()
            val b3 = readByte()
            if (b0 < 0 || b1 < 0 || b2 < 0 || b3 < 0) {
                throw EOFException("Unexpected EOF in BCJ2 target address sub-stream")
            }
            return (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        }
    }

    private val mainBuf = BufferedSubStream(mainStream)
    private val callBuf = BufferedSubStream(callStream)
    private val jumpBuf = BufferedSubStream(jumpStream)
    private val rangeBuf = BufferedSubStream(rangeStream)

    private val probs = ShortArray(256 + 2) { (BIT_MODEL_TOTAL ushr 1).toShort() }
    private var range = -1
    private var code = 0
    private var rcInitialized = false

    private var ip = 0
    private var prevByte = 0
    private val pending = ByteArray(4)
    private var pendingOff = 0
    private var pendingLen = 0
    private var eof = false

    private fun initRangeCoder() {
        val lead = rangeBuf.readByte()
        if (lead < 0) throw EOFException("Unexpected EOF in BCJ2 range stream")
        require(lead == 0) { "Corrupt BCJ2 range stream: expected leading 0x00, got 0x${lead.toString(16)}" }
        var c = 0
        repeat(4) {
            val b = rangeBuf.readByte()
            if (b < 0) throw EOFException("Unexpected EOF initializing BCJ2 range decoder")
            c = (c shl 8) or b
        }
        code = c
        range = -1
        rcInitialized = true
    }

    private fun decodeBit(probIdx: Int): Int {
        val prob = probs[probIdx].toInt() and 0xFFFF
        val bound = (range ushr NUM_BIT_MODEL_TOTAL_BITS) * prob
        val bit: Int
        if (unsignedLessThan(code, bound)) {
            range = bound
            probs[probIdx] = (prob + ((BIT_MODEL_TOTAL - prob) ushr NUM_MOVE_BITS)).toShort()
            bit = 0
        } else {
            range -= bound
            code -= bound
            probs[probIdx] = (prob - (prob ushr NUM_MOVE_BITS)).toShort()
            bit = 1
        }
        if ((range ushr 24) == 0) {
            range = range shl 8
            val b = rangeBuf.readByte()
            if (b < 0) throw EOFException("Unexpected EOF in BCJ2 range decoder")
            code = (code shl 8) or b
        }
        return bit
    }

    override fun read(): Int {
        if (!rcInitialized) initRangeCoder()
        if (pendingOff < pendingLen) {
            return pending[pendingOff++].toInt() and 0xFF
        }
        if (eof) return -1

        val b = mainBuf.readByte()
        if (b < 0) {
            eof = true
            return -1
        }
        ip++

        val probIdx = when {
            b == 0xE8 -> prevByte
            b == 0xE9 -> 256
            prevByte == 0x0F && (b and 0xF0) == 0x80 -> 257
            else -> -1
        }

        if (probIdx < 0 || decodeBit(probIdx) == 0) {
            prevByte = b
            return b
        }

        val targetAbs = (if (b == 0xE8) callBuf else jumpBuf).readBigEndianInt()
        ip += 4
        val rel = targetAbs - ip
        pending[0] = rel.toByte()
        pending[1] = (rel ushr 8).toByte()
        pending[2] = (rel ushr 16).toByte()
        pending[3] = (rel ushr 24).toByte()
        pendingOff = 0
        pendingLen = 4
        prevByte = (rel ushr 24) and 0xFF
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (!rcInitialized) initRangeCoder()
        var count = 0
        while (count < len) {
            while (pendingOff < pendingLen && count < len) {
                b[off + count++] = pending[pendingOff++]
            }
            if (count >= len || eof) break

            val v = mainBuf.readByte()
            if (v < 0) {
                eof = true
                break
            }
            ip++

            val probIdx = when {
                v == 0xE8 -> prevByte
                v == 0xE9 -> 256
                prevByte == 0x0F && (v and 0xF0) == 0x80 -> 257
                else -> -1
            }

            if (probIdx < 0 || decodeBit(probIdx) == 0) {
                prevByte = v
                b[off + count++] = v.toByte()
            } else {
                b[off + count++] = v.toByte()
                val targetAbs = (if (v == 0xE8) callBuf else jumpBuf).readBigEndianInt()
                ip += 4
                val rel = targetAbs - ip
                pending[0] = rel.toByte()
                pending[1] = (rel ushr 8).toByte()
                pending[2] = (rel ushr 16).toByte()
                pending[3] = (rel ushr 24).toByte()
                pendingOff = 0
                pendingLen = 4
                prevByte = (rel ushr 24) and 0xFF
            }
        }
        return if (count > 0) count else -1
    }

    override fun close() {
        var firstErr: Throwable? = null
        for (stream in arrayOf(mainStream, callStream, jumpStream, rangeStream)) {
            try {
                stream.close()
            } catch (t: Throwable) {
                if (firstErr == null) firstErr = t else firstErr.addSuppressed(t)
            }
        }
        if (firstErr != null) throw firstErr
    }
}

private object SevenZipCrypto {
    private const val MAX_KDF_POWER = 24

    fun deriveAes256Key(password: String, salt: ByteArray, numCyclesPower: Int): ByteArray {
        require(numCyclesPower in 0..MAX_KDF_POWER) {
            "7z AES KDF cycle power ($numCyclesPower) exceeds safety limit ($MAX_KDF_POWER)"
        }
        val pwUtf16 = password.toByteArray(Charsets.UTF_16LE)
        val sha256 = MessageDigest.getInstance("SHA-256")
        val rounds = 1L shl numCyclesPower
        val counter = ByteArray(8)

        for (i in 0L until rounds) {
            if (salt.isNotEmpty()) sha256.update(salt)
            sha256.update(pwUtf16)
            counter[0] = i.toByte()
            counter[1] = (i ushr 8).toByte()
            counter[2] = (i ushr 16).toByte()
            counter[3] = (i ushr 24).toByte()
            counter[4] = (i ushr 32).toByte()
            counter[5] = (i ushr 40).toByte()
            counter[6] = (i ushr 48).toByte()
            counter[7] = (i ushr 56).toByte()
            sha256.update(counter)
        }
        return sha256.digest()
    }

    fun wrapAesStream(
        encryptedInput: InputStream,
        properties: ByteArray,
        unpackedSize: Long,
        password: String?,
    ): InputStream {
        require(!password.isNullOrEmpty()) {
            "7z stream or header is AES-256 encrypted, but no password was provided"
        }
        require(properties.isNotEmpty()) { "Corrupt 7z AES properties (empty)" }
        val firstByte = properties[0].toInt() and 0xFF
        val numCyclesPower = firstByte and 0x3F

        val salt: ByteArray
        val iv = ByteArray(16)
        if ((firstByte and 0xC0) == 0) {
            salt = ByteArray(0)
        } else {
            require(properties.size >= 2) { "Corrupt 7z AES properties (truncated salt/IV sizes)" }
            val secondByte = properties[1].toInt() and 0xFF
            val saltSize = ((firstByte ushr 7) and 1) + (secondByte ushr 4)
            val ivSize = ((firstByte ushr 6) and 1) + (secondByte and 0x0F)
            require(properties.size >= 2 + saltSize + ivSize) {
                "Corrupt 7z AES properties (expected ${2 + saltSize + ivSize} bytes, got ${properties.size})"
            }
            salt = properties.copyOfRange(2, 2 + saltSize)
            System.arraycopy(properties, 2 + saltSize, iv, 0, ivSize)
        }

        val key = deriveAes256Key(password, salt, numCyclesPower)
        val cipher = Cipher.getInstance("AES/CBC/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        }
        val cipherStream = CipherInputStream(encryptedInput, cipher)
        return if (unpackedSize >= 0L) BoundedInputStream(cipherStream, unpackedSize) else cipherStream
    }
}

private object SevenZipCodecs {
    val COPY = byteArrayOf(0x00)
    val DELTA = byteArrayOf(0x03)
    val LZMA = byteArrayOf(0x03, 0x01, 0x01)
    val LZMA2 = byteArrayOf(0x21)
    val DEFLATE = byteArrayOf(0x04, 0x01, 0x08)
    val BZIP2 = byteArrayOf(0x04, 0x02, 0x02)
    val BCJ_X86 = byteArrayOf(0x03, 0x03, 0x01, 0x03)
    val BCJ2 = byteArrayOf(0x03, 0x03, 0x01, 0x1B)
    val AES256 = byteArrayOf(0x06, 0xF1.toByte(), 0x07, 0x01)

    fun describe(id: ByteArray): String = when {
        id.contentEquals(COPY) -> "Copy"
        id.contentEquals(DELTA) -> "Delta"
        id.contentEquals(LZMA) -> "LZMA"
        id.contentEquals(LZMA2) -> "LZMA2"
        id.contentEquals(DEFLATE) -> "Deflate"
        id.contentEquals(BZIP2) -> "BZip2"
        id.contentEquals(BCJ_X86) -> "BCJ"
        id.contentEquals(BCJ2) -> "BCJ2"
        id.contentEquals(AES256) -> "AES256"
        else -> id.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase() }
    }

    private fun parseOptionalStartOffset(props: ByteArray): Int = when (props.size) {
        0 -> 0
        4 -> ByteBuffer.wrap(props).order(ByteOrder.LITTLE_ENDIAN).int
        else -> throw IllegalArgumentException("Unexpected 7z branch filter property size: ${props.size}")
    }

    fun openCoderStream(
        coder: SevenZipCoder,
        inputs: List<InputStream>,
        unpackedSize: Long,
        password: String?,
        maxDictionarySize: Long,
    ): InputStream {
        val id = coder.codecId
        if (id.contentEquals(BCJ2)) {
            require(inputs.size == 4) { "BCJ2 requires 4 input streams, got ${inputs.size}" }
            return SevenZipBcj2InputStream(inputs[0], inputs[1], inputs[2], inputs[3])
        }

        require(inputs.size == 1) { "Codec ${describe(id)} expects 1 input stream, got ${inputs.size}" }
        val rawIn = inputs[0]

        return when {
            id.contentEquals(COPY) -> rawIn
            id.contentEquals(LZMA) -> LzmaInputStream(rawIn, coder.properties, unpackedSize, maxDictionarySize)
            id.contentEquals(LZMA2) -> Lzma2InputStream(rawIn, coder.properties, unpackedSize, maxDictionarySize)
            id.contentEquals(DEFLATE) -> {
                val inflater = Inflater(true)
                object : InflaterInputStream(rawIn, inflater, 65536) {
                    private var isClosed = false

                    override fun close() {
                        if (isClosed) return
                        isClosed = true
                        try {
                            super.close()
                        } finally {
                            inflater.end()
                        }
                    }
                }
            }
            id.contentEquals(BZIP2) -> BZip2InputStream(rawIn)
            id.contentEquals(DELTA) -> SevenZipDeltaFilterInputStream(rawIn, coder.properties)
            id.contentEquals(BCJ_X86) -> SevenZipBcjX86InputStream(rawIn, parseOptionalStartOffset(coder.properties))
            id.contentEquals(AES256) -> SevenZipCrypto.wrapAesStream(rawIn, coder.properties, unpackedSize, password)
            else -> throw UnsupportedOperationException("Unsupported 7z codec ID: ${describe(id)}")
        }
    }
}

internal class SevenZipCoder(
    val codecId: ByteArray,
    val numInStreams: Int,
    val numOutStreams: Int,
    val properties: ByteArray,
)

internal data class SevenZipBindPair(
    val inIndex: Int,
    val outIndex: Int,
)

internal class SevenZipFolder(
    val coders: List<SevenZipCoder>,
    val bindPairs: List<SevenZipBindPair>,
    val packedStreamIndices: IntArray,
    val unpackSizes: LongArray,
    val unpackCrc: Int?,
    var firstPackStreamIndex: Int = 0,
    var numUnpackStreams: Int = 1,
) {
    val totalOutStreams: Int = coders.sumOf { it.numOutStreams }

    val finalOutStreamIndex: Int = run {
        val boundOuts = bindPairs.mapTo(HashSet()) { it.outIndex }
        (0 until totalOutStreams).firstOrNull { it !in boundOuts }
            ?: throw IllegalStateException("Corrupt 7z folder: no unbound final output stream")
    }

    val finalUnpackSize: Long get() = unpackSizes[finalOutStreamIndex]
    val isEncrypted: Boolean get() = coders.any { it.codecId.contentEquals(SevenZipCodecs.AES256) }
}

internal class SevenZipPackInfo(
    packPos: Long,
    val packSizes: LongArray,
) {
    val streamOffsets: LongArray = LongArray(packSizes.size).apply {
        var cur = 32L + packPos
        for (i in packSizes.indices) {
            this[i] = cur
            cur += packSizes[i]
        }
    }
}

private data class SevenZipSubStream(
    val folderIndex: Int,
    val substreamIndexInFolder: Int,
    val offsetInFolder: Long,
    val unpackSize: Long,
    val crc32: Int?,
)

private class SevenZipStreamsInfo(
    val packInfo: SevenZipPackInfo?,
    val folders: List<SevenZipFolder>,
    val subStreams: List<SevenZipSubStream>,
)

internal data class SevenZipEntry(
    val entryIndex: Int,
    val filename: String,
    val folderIndex: Int,
    val substreamIndexInFolder: Int,
    val unpackSize: Long,
    val dataCrc32: Int?,
    val isDir: Boolean,
    val isAnti: Boolean,
    val isSolid: Boolean,
    val isEncrypted: Boolean,
)

internal class SevenZipIndex(
    val resolvedUrl: String,
    val archiveSize: Long,
    val packInfo: SevenZipPackInfo? = null,
    val folders: List<SevenZipFolder> = emptyList(),
    val entries: List<SevenZipEntry> = emptyList(),
    val eTag: String? = null,
    val lastModified: String? = null,
) {
    val entriesByFolder: Map<Int, List<SevenZipEntry>> by lazy {
        entries
            .filter { !it.isDir && !it.isAnti && it.folderIndex >= 0 }
            .groupBy { it.folderIndex }
            .mapValues { (_, list) -> list.sortedBy { it.substreamIndexInFolder } }
    }
}

private object SevenZipNid {
    const val END = 0x00
    const val HEADER = 0x01
    const val ARCHIVE_PROPERTIES = 0x02
    const val ADDITIONAL_STREAMS_INFO = 0x03
    const val MAIN_STREAMS_INFO = 0x04
    const val FILES_INFO = 0x05
    const val PACK_INFO = 0x06
    const val UNPACK_INFO = 0x07
    const val SUB_STREAMS_INFO = 0x08
    const val SIZE = 0x09
    const val CRC = 0x0A
    const val FOLDER = 0x0B
    const val CODERS_UNPACK_SIZE = 0x0C
    const val NUM_UNPACK_STREAM = 0x0D
    const val EMPTY_STREAM = 0x0E
    const val EMPTY_FILE = 0x0F
    const val ANTI = 0x10
    const val NAME = 0x11
    const val ENCODED_HEADER = 0x17
}

private fun openFolderDecodedStream(
    folder: SevenZipFolder,
    packInfo: SevenZipPackInfo,
    openPackSlice: (packStreamIdx: Int, fileOffset: Long, length: Long) -> InputStream,
    password: String?,
    maxDictionarySize: Long = DEFAULT_MAX_DICTIONARY_SIZE,
): InputStream {
    val numCoders = folder.coders.size
    val coderInOffset = IntArray(numCoders)
    val coderOutOffset = IntArray(numCoders)
    var inAcc = 0
    var outAcc = 0
    for (c in 0 until numCoders) {
        coderInOffset[c] = inAcc
        coderOutOffset[c] = outAcc
        inAcc += folder.coders[c].numInStreams
        outAcc += folder.coders[c].numOutStreams
    }

    val bindByIn = folder.bindPairs.associateBy { it.inIndex }

    fun resolveOutStream(globalOut: Int): InputStream {
        var coderIdx = -1
        for (c in 0 until numCoders) {
            val start = coderOutOffset[c]
            val end = start + folder.coders[c].numOutStreams
            if (globalOut in start until end) {
                coderIdx = c
                break
            }
        }
        require(coderIdx >= 0) { "Invalid 7z folder output stream index: $globalOut" }
        val coder = folder.coders[coderIdx]
        val inputs = ArrayList<InputStream>(coder.numInStreams)

        try {
            for (localIn in 0 until coder.numInStreams) {
                val globalIn = coderInOffset[coderIdx] + localIn
                val bind = bindByIn[globalIn]
                if (bind != null) {
                    val srcStream = resolveOutStream(bind.outIndex)
                    val srcSize = folder.unpackSizes[bind.outIndex]
                    inputs.add(if (srcSize >= 0L) BoundedInputStream(srcStream, srcSize) else srcStream)
                } else {
                    val folderPackIdx = folder.packedStreamIndices.indexOf(globalIn)
                    require(folderPackIdx >= 0) { "Unbound 7z input stream $globalIn missing packed stream mapping" }
                    val globalPackIdx = folder.firstPackStreamIndex + folderPackIdx
                    require(globalPackIdx in packInfo.packSizes.indices) {
                        "7z packed stream index $globalPackIdx out of bounds (total=${packInfo.packSizes.size})"
                    }
                    val sliceOff = packInfo.streamOffsets[globalPackIdx]
                    val sliceLen = packInfo.packSizes[globalPackIdx]
                    inputs.add(openPackSlice(globalPackIdx, sliceOff, sliceLen))
                }
            }

            return SevenZipCodecs.openCoderStream(
                coder = coder,
                inputs = inputs,
                unpackedSize = folder.unpackSizes[globalOut],
                password = password,
                maxDictionarySize = maxDictionarySize,
            )
        } catch (t: Throwable) {
            inputs.forEach { runCatching { it.close() } }
            throw t
        }
    }

    return resolveOutStream(folder.finalOutStreamIndex)
}

private class ResponseInputStream(
    private val response: Response,
    private val cancelSignal: SevenZipCancelSignal,
) : InputStream() {
    private val stream = response.body.byteStream()

    override fun read(): Int {
        cancelSignal.checkCanceled()
        return stream.read()
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        cancelSignal.checkCanceled()
        return stream.read(b, off, len)
    }

    override fun close() {
        response.close()
    }
}

private fun openRemoteRangeStream(
    url: HttpUrl,
    totalSize: Long,
    offset: Long,
    length: Long,
    client: OkHttpClient,
    headers: Headers,
    cancelSignal: SevenZipCancelSignal,
    streamCancelSignal: SevenZipCancelSignal = cancelSignal,
    expectedETag: String? = null,
    expectedLastModified: String? = null,
): InputStream {
    if (length == 0L) return ByteArrayInputStream(ByteArray(0))
    cancelSignal.checkCanceled()

    val end = minOf(totalSize - 1L, offset + length - 1L)
    if (offset > end) throw EOFException("Requested range out of bounds: $offset..$end (size=$totalSize)")

    val req = Request.Builder()
        .url(url)
        .headers(headers)
        .range(offset..end)
        .header("Accept-Encoding", "identity")
        .cacheControl(NO_STORE_CACHE_CONTROL)
        .build()

    val call = client.newCall(req)
    cancelSignal.attachCall(call)
    val response = try {
        call.execute()
    } finally {
        cancelSignal.detachCall(call)
    }

    try {
        val status = response.code
        val contentType = response.header("Content-Type").orEmpty()
        if (contentType.contains("text/html", ignoreCase = true)) {
            throw IOException("Server returned HTML instead of 7z data (HTTP $status)")
        }
        if (status == 200 && (offset > 0L || length < totalSize)) {
            throw IOException("Server ignored Range header (HTTP 200 instead of 206)")
        }
        if (status != 206 && status != 200) {
            throw IOException("Unexpected HTTP status $status for bytes=$offset-$end")
        }
        if (expectedETag != null) {
            val actualETag = response.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
            if (actualETag != null && actualETag != expectedETag) {
                throw IOException("Remote 7z archive changed on server (ETag mismatch)")
            }
        }
        if (expectedLastModified != null) {
            val actualLastMod = response.header("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }
            if (actualLastMod != null && actualLastMod != expectedLastModified) {
                throw IOException("Remote 7z archive changed on server (Last-Modified mismatch)")
            }
        }
        return ResponseInputStream(response, streamCancelSignal)
    } catch (t: Throwable) {
        response.close()
        throw t
    }
}

internal class SevenZipRangeSeeker private constructor(
    val httpUrl: HttpUrl,
    private val client: OkHttpClient,
    private val headers: Headers,
    val size: Long,
    private val readAheadBytes: Int,
    private val cancelSignal: SevenZipCancelSignal,
    initialData: ByteArray?,
    initialETag: String?,
    initialLastModified: String?,
) {
    @Volatile
    var eTag: String? = initialETag
        private set

    @Volatile
    var lastModified: String? = initialLastModified
        private set

    private class CachedWindow(val start: Long, val data: ByteArray)

    private val pageCache = object : LinkedHashMap<Long, CachedWindow>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, CachedWindow>): Boolean = size > 8
    }

    init {
        if (initialData != null && initialData.isNotEmpty()) {
            pageCache[0L] = CachedWindow(0L, initialData)
        }
    }

    companion object {
        fun create(
            rawUrl: String,
            client: OkHttpClient,
            headers: Headers,
            readAheadBytes: Int = 16 * 1024,
            cancelSignal: SevenZipCancelSignal = SevenZipCancelSignal(),
        ): SevenZipRangeSeeker {
            cancelSignal.checkCanceled()
            val req = Request.Builder()
                .url(rawUrl.toHttpUrl())
                .headers(headers)
                .range(0L..31L)
                .header("Accept-Encoding", "identity")
                .cacheControl(NO_STORE_CACHE_CONTROL)
                .build()

            val call = client.newCall(req)
            cancelSignal.attachCall(call)
            val response = try {
                call.execute()
            } finally {
                cancelSignal.detachCall(call)
            }

            response.use { resp ->
                val finalUrl = resp.request.url
                val status = resp.code
                val contentType = resp.header("Content-Type").orEmpty()
                if (contentType.contains("text/html", ignoreCase = true)) {
                    throw IOException("Server returned HTML instead of 7z archive (HTTP $status)")
                }
                if (status != 206 && status != 200) {
                    throw IOException("Failed to probe 7z archive (HTTP $status)")
                }

                val eTag = resp.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                val lastModified = resp.header("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }

                val contentRange = resp.header("Content-Range").orEmpty()
                val totalFromRange = contentRange.substringAfterLast('/', "").toLongOrNull() ?: -1L
                val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L

                val totalSize: Long
                val initialBytes: ByteArray
                if (status == 206) {
                    totalSize = totalFromRange
                    initialBytes = resp.body.bytes()
                } else {
                    if (contentLength !in 32L..SMALL_ARCHIVE_INLINE_LIMIT) {
                        throw IOException("Server does not support HTTP Range requests (HTTP 200, size=$contentLength)")
                    }
                    totalSize = contentLength
                    initialBytes = resp.body.bytes()
                }

                require(totalSize >= 32L) { "File too small ($totalSize bytes) to be a valid 7z archive" }
                return SevenZipRangeSeeker(
                    httpUrl = finalUrl,
                    client = client,
                    headers = headers,
                    size = totalSize,
                    readAheadBytes = readAheadBytes,
                    cancelSignal = cancelSignal,
                    initialData = initialBytes,
                    initialETag = eTag,
                    initialLastModified = lastModified,
                )
            }
        }
    }

    fun fetchRange(start: Long, end: Long): ByteArray {
        val s = maxOf(0L, start)
        val e = minOf(size - 1L, end)
        if (s > e) throw EOFException("Requested range out of bounds: $s..$e (size=$size)")
        val expectedLen = e - s + 1L
        require(expectedLen <= Int.MAX_VALUE.toLong()) {
            "Single chunk request exceeds 2 GB ($expectedLen bytes)"
        }

        val hit = pageCache.values.firstOrNull { s >= it.start && e < it.start + it.data.size }
        if (hit != null) {
            pageCache[hit.start]
            val innerStart = (s - hit.start).toInt()
            return hit.data.copyOfRange(innerStart, innerStart + expectedLen.toInt())
        }

        cancelSignal.checkCanceled()
        val req = Request.Builder()
            .url(httpUrl)
            .headers(headers)
            .range(s..e)
            .header("Accept-Encoding", "identity")
            .cacheControl(NO_STORE_CACHE_CONTROL)
            .build()

        val call = client.newCall(req)
        cancelSignal.attachCall(call)
        val response = try {
            call.execute()
        } finally {
            cancelSignal.detachCall(call)
        }

        return response.use { resp ->
            val status = resp.code
            val contentType = resp.header("Content-Type").orEmpty()
            if (contentType.contains("text/html", ignoreCase = true)) {
                throw IOException("Server returned HTML instead of 7z range (HTTP $status)")
            }
            if (status == 200 && (s > 0L || expectedLen < size)) {
                throw IOException("Server ignored Range header (HTTP 200 instead of 206)")
            }
            if (status != 206 && status != 200) {
                throw IOException("Unexpected HTTP status $status for bytes=$s-$e")
            }
            if (eTag == null) {
                eTag = resp.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
            }
            if (lastModified == null) {
                lastModified = resp.header("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }
            }
            resp.body.bytes()
        }
    }

    fun readAt(offset: Long, dest: ByteArray, destOff: Int, len: Int, maxEnd: Long = size - 1L): Int {
        if (len == 0) return 0
        val effectiveEnd = minOf(size - 1L, maxEnd)
        if (offset > effectiveEnd) return 0

        val hit = pageCache.values.firstOrNull { offset in it.start until (it.start + it.data.size) }
        if (hit != null) {
            pageCache[hit.start]
            val innerOff = (offset - hit.start).toInt()
            val maxAvail = minOf(
                hit.data.size - innerOff,
                (effectiveEnd - offset + 1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            )
            if (maxAvail > 0) {
                val toCopy = minOf(len, maxAvail)
                System.arraycopy(hit.data, innerOff, dest, destOff, toCopy)
                return toCopy
            }
        }

        val windowLen = maxOf(len.toLong(), readAheadBytes.toLong())
        val fetchEnd = minOf(effectiveEnd, offset + windowLen - 1L)
        val data = fetchRange(offset, fetchEnd)
        if (data.isEmpty()) return 0

        pageCache[offset] = CachedWindow(offset, data)

        val toCopy = minOf(len, data.size)
        System.arraycopy(data, 0, dest, destOff, toCopy)
        return toCopy
    }
}

private class RemoteSliceInputStream(
    private val seeker: SevenZipRangeSeeker,
    private val sliceStart: Long,
    private val sliceLength: Long,
    private val groupMaxEnd: Long,
) : InputStream() {
    private var offset = 0L

    override fun read(): Int {
        val b = ByteArray(1)
        val n = read(b, 0, 1)
        return if (n <= 0) -1 else b[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val remaining = sliceLength - offset
        if (remaining <= 0L) return -1
        val toRead = minOf(len.toLong(), remaining).toInt()
        val n = seeker.readAt(sliceStart + offset, b, off, toRead, maxEnd = groupMaxEnd)
        if (n <= 0) return -1
        offset += n
        return n
    }
}

// SzArEx_Open2 (1:1 with C/7zArcIn.c)
private class SevenZipMetadataParser(
    private val seeker: SevenZipRangeSeeker,
    private val password: String?,
    private val maxDictionarySize: Long,
) {
    private val additionalStreams = mutableListOf<ByteArray>()

    fun parseIndex(): SevenZipIndex {
        require(seeker.size >= 32L) { "File too small (${seeker.size} bytes) to be a valid 7z archive" }
        val startHeader = seeker.fetchRange(0L, 31L)
        require(startHeader.size == 32) { "Truncated 7z start header (${startHeader.size} bytes)" }

        val expectedSig = byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C)
        require(startHeader.copyOfRange(0, 6).contentEquals(expectedSig)) {
            "Not a valid 7z archive (bad signature)"
        }
        val majorVer = startHeader[6].toInt() and 0xFF
        require(majorVer == 0) { "Unsupported 7z major format version: $majorVer" }

        val bb = ByteBuffer.wrap(startHeader).order(ByteOrder.LITTLE_ENDIAN)
        val startHeaderCrc = bb.getInt(8)
        val nextHeaderOffset = bb.getLong(12)
        val nextHeaderSize = bb.getLong(20)
        val nextHeaderCrc = bb.getInt(28)

        val calcStartCrc = CRC32().apply { update(startHeader, 12, 20) }.value.toInt()
        require(calcStartCrc == startHeaderCrc) {
            "Corrupt 7z Start Header CRC32"
        }

        if (nextHeaderSize == 0L) {
            return SevenZipIndex(
                resolvedUrl = seeker.httpUrl.toString(),
                archiveSize = seeker.size,
                eTag = seeker.eTag,
                lastModified = seeker.lastModified,
            )
        }

        require(nextHeaderOffset >= 0L && nextHeaderSize in 1L..MAX_HEADER_SIZE) {
            "Invalid 7z NextHeader bounds: offset=$nextHeaderOffset, size=$nextHeaderSize"
        }
        val headerFilePos = 32L + nextHeaderOffset
        require(headerFilePos + nextHeaderSize <= seeker.size) {
            "7z NextHeader extends beyond EOF ($headerFilePos + $nextHeaderSize > ${seeker.size})"
        }

        var headerBytes = seeker.fetchRange(headerFilePos, headerFilePos + nextHeaderSize - 1L)
        val calcNextCrc = CRC32().apply { update(headerBytes) }.value.toInt()
        require(calcNextCrc == nextHeaderCrc) {
            "Corrupt 7z NextHeader CRC32"
        }

        var depth = 0
        while (true) {
            require(++depth <= 4) { "7z EncodedHeader nesting depth exceeded safety limit" }
            val reader = SevenZipBufferReader(headerBytes)
            val nid = reader.readUnsignedByte()

            if (nid == SevenZipNid.ENCODED_HEADER) {
                val encStreams = readStreamsInfo(reader)
                val encPackInfo = encStreams.packInfo
                    ?: throw IllegalStateException("7z EncodedHeader missing PackInfo")
                require(encStreams.folders.size == 1) {
                    "Expected 1 folder in 7z EncodedHeader, got ${encStreams.folders.size}"
                }
                val encFolder = encStreams.folders[0]

                val decodedStream = openFolderDecodedStream(
                    folder = encFolder,
                    packInfo = encPackInfo,
                    openPackSlice = { _, off, len ->
                        RemoteSliceInputStream(seeker, off, len, off + len - 1L)
                    },
                    password = password,
                    maxDictionarySize = maxDictionarySize,
                )
                val unpackedLen = encFolder.finalUnpackSize
                require(unpackedLen in 0L..MAX_HEADER_SIZE) {
                    "Unreasonable 7z EncodedHeader unpacked size: $unpackedLen"
                }
                val unpackedHeader = decodedStream.use { readExactStream(it, unpackedLen.toInt()) }
                if (encFolder.unpackCrc != null) {
                    val crc = CRC32().apply { update(unpackedHeader) }.value.toInt()
                    require(crc == encFolder.unpackCrc) {
                        "7z EncodedHeader CRC32 mismatch (wrong password or corrupt header)"
                    }
                }
                headerBytes = unpackedHeader
                continue
            }

            require(nid == SevenZipNid.HEADER) {
                "Unexpected top-level 7z header NID: 0x${nid.toString(16)}"
            }
            return parseMainHeader(reader)
        }
    }

    private fun parseMainHeader(reader: SevenZipBufferReader): SevenZipIndex {
        var mainStreams: SevenZipStreamsInfo? = null
        var entries: List<SevenZipEntry> = emptyList()

        while (true) {
            when (val nid = reader.readUnsignedByte()) {
                SevenZipNid.END -> break
                SevenZipNid.ARCHIVE_PROPERTIES -> skipArchiveProperties(reader)
                SevenZipNid.ADDITIONAL_STREAMS_INFO -> {
                    val addInfo = readStreamsInfo(reader)
                    decodeAdditionalStreams(addInfo)
                }
                SevenZipNid.MAIN_STREAMS_INFO -> {
                    mainStreams = readStreamsInfo(reader)
                }
                SevenZipNid.FILES_INFO -> {
                    entries = readFilesInfo(reader, mainStreams)
                }
                else -> throw IllegalStateException("Unexpected NID in 7z HEADER: 0x${nid.toString(16)}")
            }
        }

        return SevenZipIndex(
            resolvedUrl = seeker.httpUrl.toString(),
            archiveSize = seeker.size,
            packInfo = mainStreams?.packInfo,
            folders = mainStreams?.folders ?: emptyList(),
            entries = entries,
            eTag = seeker.eTag,
            lastModified = seeker.lastModified,
        )
    }

    private fun skipArchiveProperties(reader: SevenZipBufferReader) {
        while (true) {
            val propType = reader.readUnsignedByte()
            if (propType == SevenZipNid.END) break
            val propSize = reader.readCheckedInt("ArchiveProperty size")
            reader.skip(propSize)
        }
    }

    private fun decodeAdditionalStreams(info: SevenZipStreamsInfo) {
        val packInfo = info.packInfo ?: return
        for (folder in info.folders) {
            val unpackedLen = folder.finalUnpackSize
            require(unpackedLen in 0L..MAX_HEADER_SIZE) {
                "Unreasonable 7z AdditionalStream unpacked size: $unpackedLen"
            }
            val stream = openFolderDecodedStream(
                folder = folder,
                packInfo = packInfo,
                openPackSlice = { _, off, len ->
                    RemoteSliceInputStream(seeker, off, len, off + len - 1L)
                },
                password = password,
                maxDictionarySize = maxDictionarySize,
            )
            val data = stream.use { readExactStream(it, unpackedLen.toInt()) }
            additionalStreams.add(data)
        }
    }

    private fun readStreamsInfo(reader: SevenZipBufferReader): SevenZipStreamsInfo {
        var packInfo: SevenZipPackInfo? = null
        var folders: List<SevenZipFolder> = emptyList()
        var subStreams: List<SevenZipSubStream> = emptyList()

        while (true) {
            when (val nid = reader.readUnsignedByte()) {
                SevenZipNid.END -> break
                SevenZipNid.PACK_INFO -> packInfo = readPackInfo(reader)
                SevenZipNid.UNPACK_INFO -> folders = readUnpackInfo(reader)
                SevenZipNid.SUB_STREAMS_INFO -> subStreams = readSubStreamsInfo(reader, folders)
                else -> throw IllegalStateException("Unexpected NID in 7z StreamsInfo: 0x${nid.toString(16)}")
            }
        }

        if (subStreams.isEmpty() && folders.isNotEmpty()) {
            val defaultSubs = ArrayList<SevenZipSubStream>(folders.size)
            for ((fIdx, folder) in folders.withIndex()) {
                defaultSubs.add(
                    SevenZipSubStream(
                        folderIndex = fIdx,
                        substreamIndexInFolder = 0,
                        offsetInFolder = 0L,
                        unpackSize = folder.finalUnpackSize,
                        crc32 = folder.unpackCrc,
                    ),
                )
            }
            subStreams = defaultSubs
        }

        return SevenZipStreamsInfo(packInfo, folders, subStreams)
    }

    private fun readPackInfo(reader: SevenZipBufferReader): SevenZipPackInfo {
        val packPos = reader.readUint64()
        val numPackStreams = reader.readCheckedInt("numPackStreams")
        var packSizes = LongArray(numPackStreams)

        while (true) {
            when (val nid = reader.readUnsignedByte()) {
                SevenZipNid.END -> break
                SevenZipNid.SIZE -> {
                    packSizes = LongArray(numPackStreams) { reader.readUint64() }
                }
                SevenZipNid.CRC -> {
                    val defined = reader.readBoolVector2(numPackStreams)
                    for (isDefined in defined) {
                        if (isDefined) reader.skip(4)
                    }
                }
                else -> throw IllegalStateException("Unexpected NID in 7z PackInfo: 0x${nid.toString(16)}")
            }
        }

        return SevenZipPackInfo(packPos, packSizes)
    }

    private fun readUnpackInfo(reader: SevenZipBufferReader): List<SevenZipFolder> {
        val folderNid = reader.readUnsignedByte()
        require(folderNid == SevenZipNid.FOLDER) {
            "Expected FOLDER (0x0B) in 7z UnpackInfo, got 0x${folderNid.toString(16)}"
        }
        val numFolders = reader.readCheckedInt("numFolders")
        val folderReader = when (val external = reader.readUnsignedByte()) {
            0 -> reader
            1 -> {
                val streamIdx = reader.readCheckedInt("external folder stream index")
                require(streamIdx in additionalStreams.indices) {
                    "Invalid external folder stream index: $streamIdx"
                }
                SevenZipBufferReader(additionalStreams[streamIdx])
            }
            else -> throw IllegalStateException("Invalid 7z external flag in FOLDER: $external")
        }

        val rawFolders = ArrayList<RawFolder>(numFolders)
        var packStreamCursor = 0
        repeat(numFolders) {
            val rf = readSingleFolder(folderReader)
            rf.firstPackStreamIndex = packStreamCursor
            packStreamCursor += rf.packedStreamIndices.size
            rawFolders.add(rf)
        }

        val sizesNid = reader.readUnsignedByte()
        require(sizesNid == SevenZipNid.CODERS_UNPACK_SIZE) {
            "Expected CODERS_UNPACK_SIZE (0x0C) in 7z UnpackInfo, got 0x${sizesNid.toString(16)}"
        }
        for (rf in rawFolders) {
            rf.unpackSizes = LongArray(rf.totalOutStreams) { reader.readUint64() }
        }

        var nextNid = reader.readUnsignedByte()
        if (nextNid == SevenZipNid.CRC) {
            val defined = reader.readBoolVector2(numFolders)
            for (f in 0 until numFolders) {
                if (defined[f]) {
                    rawFolders[f].unpackCrc = reader.readInt32LE()
                }
            }
            nextNid = reader.readUnsignedByte()
        }

        require(nextNid == SevenZipNid.END) {
            "Expected END (0x00) at end of 7z UnpackInfo, got 0x${nextNid.toString(16)}"
        }

        return rawFolders.map { rf ->
            SevenZipFolder(
                coders = rf.coders,
                bindPairs = rf.bindPairs,
                packedStreamIndices = rf.packedStreamIndices,
                unpackSizes = rf.unpackSizes,
                unpackCrc = rf.unpackCrc,
                firstPackStreamIndex = rf.firstPackStreamIndex,
            )
        }
    }

    private class RawFolder(
        val coders: List<SevenZipCoder>,
        val bindPairs: List<SevenZipBindPair>,
        val packedStreamIndices: IntArray,
        val totalOutStreams: Int,
    ) {
        var unpackSizes: LongArray = LongArray(totalOutStreams)
        var unpackCrc: Int? = null
        var firstPackStreamIndex: Int = 0
    }

    private fun readSingleFolder(reader: SevenZipBufferReader): RawFolder {
        val numCoders = reader.readCheckedInt("numCoders")
        require(numCoders in 1..64) { "Invalid coder count in 7z folder: $numCoders" }

        val coders = ArrayList<SevenZipCoder>(numCoders)
        var totalIn = 0
        var totalOut = 0

        repeat(numCoders) {
            val flags = reader.readUnsignedByte()
            val idSize = flags and 0x0F
            val isComplex = (flags and 0x10) != 0
            val hasAttributes = (flags and 0x20) != 0
            require((flags and 0x80) == 0) { "Unsupported 7z alternative coder method flag" }

            val codecId = reader.readBytes(idSize)
            val numIn = if (isComplex) reader.readCheckedInt("coder numInStreams") else 1
            val numOut = if (isComplex) reader.readCheckedInt("coder numOutStreams") else 1
            val props = if (hasAttributes) {
                val propSize = reader.readCheckedInt("coder properties size")
                reader.readBytes(propSize)
            } else {
                ByteArray(0)
            }

            totalIn += numIn
            totalOut += numOut
            coders.add(SevenZipCoder(codecId, numIn, numOut, props))
        }

        val numBindPairs = totalOut - 1
        require(numBindPairs >= 0) { "Invalid 7z folder stream count (totalOut=$totalOut)" }
        val bindPairs = ArrayList<SevenZipBindPair>(numBindPairs)
        val boundInSet = HashSet<Int>(numBindPairs)

        repeat(numBindPairs) {
            val inIdx = reader.readCheckedInt("bindPair inIndex")
            val outIdx = reader.readCheckedInt("bindPair outIndex")
            bindPairs.add(SevenZipBindPair(inIdx, outIdx))
            boundInSet.add(inIdx)
        }

        val numPackedStreams = totalIn - numBindPairs
        require(numPackedStreams >= 1) { "Invalid 7z folder packed stream count: $numPackedStreams" }
        val packedIndices = if (numPackedStreams == 1) {
            val unbound = (0 until totalIn).firstOrNull { it !in boundInSet }
                ?: throw IllegalStateException("Corrupt 7z folder: no unbound input stream")
            intArrayOf(unbound)
        } else {
            IntArray(numPackedStreams) { reader.readCheckedInt("packedStreamIndex") }
        }

        return RawFolder(coders, bindPairs, packedIndices, totalOut)
    }

    private fun readSubStreamsInfo(
        reader: SevenZipBufferReader,
        folders: List<SevenZipFolder>,
    ): List<SevenZipSubStream> {
        val numFolders = folders.size
        val counts = IntArray(numFolders) { 1 }
        var explicitSizes: List<Long>? = null
        var explicitCrcs: List<Int?>? = null

        while (true) {
            when (val nid = reader.readUnsignedByte()) {
                SevenZipNid.END -> break
                SevenZipNid.NUM_UNPACK_STREAM -> {
                    for (f in 0 until numFolders) {
                        counts[f] = reader.readCheckedInt("numUnpackStreams")
                        folders[f].numUnpackStreams = counts[f]
                    }
                }
                SevenZipNid.SIZE -> {
                    val sizes = ArrayList<Long>()
                    for (f in 0 until numFolders) {
                        val c = counts[f]
                        if (c == 0) continue
                        var sum = 0L
                        repeat(c - 1) {
                            val sz = reader.readUint64()
                            sizes.add(sz)
                            sum += sz
                        }
                        val lastSize = folders[f].finalUnpackSize - sum
                        require(lastSize >= 0L) {
                            "7z substream sizes exceed folder unpack size ($sum > ${folders[f].finalUnpackSize})"
                        }
                        sizes.add(lastSize)
                    }
                    explicitSizes = sizes
                }
                SevenZipNid.CRC -> {
                    var numDigests = 0
                    for (f in 0 until numFolders) {
                        if (counts[f] != 1 || folders[f].unpackCrc == null) {
                            numDigests += counts[f]
                        }
                    }
                    val defined = reader.readBoolVector2(numDigests)
                    val crcs = ArrayList<Int?>(numDigests)
                    for (i in 0 until numDigests) {
                        crcs.add(if (defined[i]) reader.readInt32LE() else null)
                    }
                    explicitCrcs = crcs
                }
                else -> throw IllegalStateException("Unexpected NID in 7z SubStreamsInfo: 0x${nid.toString(16)}")
            }
        }

        val result = ArrayList<SevenZipSubStream>()
        var sizeIdx = 0
        var digestIdx = 0
        for (f in 0 until numFolders) {
            val c = counts[f]
            folders[f].numUnpackStreams = c
            var offsetInFolder = 0L
            for (s in 0 until c) {
                val sz = if (explicitSizes != null) {
                    explicitSizes[sizeIdx++]
                } else {
                    require(c == 1) { "7z SubStreamsInfo missing SIZE for multi-file folder #$f" }
                    folders[f].finalUnpackSize
                }
                val crc = if (c == 1 && folders[f].unpackCrc != null) {
                    folders[f].unpackCrc
                } else if (explicitCrcs != null) {
                    explicitCrcs[digestIdx++]
                } else {
                    null
                }
                result.add(SevenZipSubStream(f, s, offsetInFolder, sz, crc))
                offsetInFolder += sz
            }
        }
        return result
    }

    private fun readFilesInfo(
        reader: SevenZipBufferReader,
        streamsInfo: SevenZipStreamsInfo?,
    ): List<SevenZipEntry> {
        val numFiles = reader.readCheckedInt("numFiles")
        var emptyStreams = BooleanArray(numFiles)
        var emptyFileRaw: ByteArray? = null
        var antiFileRaw: ByteArray? = null
        val names = Array<String?>(numFiles) { null }

        while (true) {
            val propType = reader.readUnsignedByte()
            if (propType == SevenZipNid.END) break
            val propSize = reader.readCheckedInt("FilesInfo property size")
            val propReader = reader.slice(propSize)

            when (propType) {
                SevenZipNid.EMPTY_STREAM -> {
                    emptyStreams = propReader.readBoolVector(numFiles)
                }
                SevenZipNid.EMPTY_FILE -> {
                    emptyFileRaw = propReader.readBytes(propSize)
                }
                SevenZipNid.ANTI -> {
                    antiFileRaw = propReader.readBytes(propSize)
                }
                SevenZipNid.NAME -> {
                    val nameStream = when (val external = propReader.readUnsignedByte()) {
                        0 -> propReader
                        1 -> SevenZipBufferReader(additionalStreams[propReader.readCheckedInt("external NAME stream index")])
                        else -> throw IllegalStateException("Invalid external flag in 7z NAME: $external")
                    }
                    for (i in 0 until numFiles) {
                        names[i] = nameStream.readUtf16LeNullTerminated()
                    }
                }
                else -> Unit
            }
        }

        val emptyCount = emptyStreams.count { it }
        val emptyFiles = emptyFileRaw?.let { SevenZipBufferReader(it).readBoolVector(emptyCount) } ?: BooleanArray(0)
        val antiFiles = antiFileRaw?.let { SevenZipBufferReader(it).readBoolVector(emptyCount) } ?: BooleanArray(0)

        val folders = streamsInfo?.folders ?: emptyList()
        val subStreams = streamsInfo?.subStreams ?: emptyList()

        val entries = ArrayList<SevenZipEntry>(numFiles)
        var emptyIdx = 0
        var subStreamIdx = 0

        for (i in 0 until numFiles) {
            val filename = names[i] ?: "unnamed_$i"
            if (emptyStreams[i]) {
                val isEmptyFile = emptyFiles.getOrNull(emptyIdx) ?: false
                val isAnti = antiFiles.getOrNull(emptyIdx) ?: false
                emptyIdx++
                entries.add(
                    SevenZipEntry(
                        entryIndex = i,
                        filename = filename,
                        folderIndex = -1,
                        substreamIndexInFolder = -1,
                        unpackSize = 0L,
                        dataCrc32 = null,
                        isDir = !isEmptyFile,
                        isAnti = isAnti,
                        isSolid = false,
                        isEncrypted = false,
                    ),
                )
            } else {
                require(subStreamIdx in subStreams.indices) {
                    "7z FilesInfo has more non-empty files than SubStreams (${subStreams.size})"
                }
                val sub = subStreams[subStreamIdx++]
                val folder = folders[sub.folderIndex]
                entries.add(
                    SevenZipEntry(
                        entryIndex = i,
                        filename = filename,
                        folderIndex = sub.folderIndex,
                        substreamIndexInFolder = sub.substreamIndexInFolder,
                        unpackSize = sub.unpackSize,
                        dataCrc32 = sub.crc32,
                        isDir = false,
                        isAnti = false,
                        isSolid = folder.numUnpackStreams > 1,
                        isEncrypted = folder.isEncrypted,
                    ),
                )
            }
        }

        return entries
    }
}

internal fun indexRemote7z(
    seeker: SevenZipRangeSeeker,
    password: String? = null,
    maxDictionarySize: Long = DEFAULT_MAX_DICTIONARY_SIZE,
): SevenZipIndex = SevenZipMetadataParser(seeker, password, maxDictionarySize).parseIndex()

private fun readEntryVerified(
    stream: InputStream,
    entry: SevenZipEntry,
    cancelSignal: SevenZipCancelSignal,
): ByteArray {
    require(entry.unpackSize in 0L..MAX_IMAGE_BYTES) {
        "7z entry '${entry.filename}' size (${entry.unpackSize} bytes) exceeds limit ($MAX_IMAGE_BYTES bytes)"
    }
    val size = entry.unpackSize.toInt()
    if (size == 0) return ByteArray(0)

    val out = ByteArray(size)
    val crc = CRC32()
    var off = 0
    while (off < size) {
        cancelSignal.checkCanceled()
        val n = stream.read(out, off, size - off)
        if (n <= 0) {
            throw EOFException("Unexpected EOF extracting 7z entry '${entry.filename}' (missing ${size - off} bytes)")
        }
        crc.update(out, off, n)
        off += n
    }
    if (entry.dataCrc32 != null) {
        val actualCrc = crc.value.toInt()
        require(actualCrc == entry.dataCrc32) {
            "CRC32 checksum mismatch for 7z entry '${entry.filename}'"
        }
    }
    return out
}

private fun skipEntryVerified(
    stream: InputStream,
    entry: SevenZipEntry,
    scratch: ByteArray,
    cancelSignal: SevenZipCancelSignal,
) {
    val crc = CRC32()
    var remaining = entry.unpackSize
    while (remaining > 0L) {
        cancelSignal.checkCanceled()
        val toRead = minOf(remaining, scratch.size.toLong()).toInt()
        val n = stream.read(scratch, 0, toRead)
        if (n <= 0) {
            throw EOFException("Unexpected EOF skipping solid 7z entry '${entry.filename}'")
        }
        crc.update(scratch, 0, n)
        remaining -= n
    }
    if (entry.dataCrc32 != null) {
        val actualCrc = crc.value.toInt()
        require(actualCrc == entry.dataCrc32) {
            "CRC32 checksum mismatch on preceding solid 7z entry '${entry.filename}'"
        }
    }
}

internal fun extractNonSolid7zEntry(
    index: SevenZipIndex,
    entry: SevenZipEntry,
    client: OkHttpClient,
    headers: Headers,
    cancelSignal: SevenZipCancelSignal,
    password: String? = null,
    maxDictionarySize: Long = DEFAULT_MAX_DICTIONARY_SIZE,
): ByteArray {
    if (entry.folderIndex < 0 || entry.unpackSize == 0L) return ByteArray(0)
    val packInfo = index.packInfo
        ?: throw IllegalStateException("Cannot extract 7z folder #${entry.folderIndex}: missing PackInfo")
    val folder = index.folders[entry.folderIndex]
    val url = index.resolvedUrl.toHttpUrl()

    return openFolderDecodedStream(
        folder = folder,
        packInfo = packInfo,
        openPackSlice = { _, off, len ->
            openRemoteRangeStream(
                url = url,
                totalSize = index.archiveSize,
                offset = off,
                length = len,
                client = client,
                headers = headers,
                cancelSignal = cancelSignal,
                expectedETag = index.eTag,
                expectedLastModified = index.lastModified,
            )
        },
        password = password,
        maxDictionarySize = maxDictionarySize,
    ).use { decoded ->
        readEntryVerified(decoded, entry, cancelSignal)
    }
}

private class SolidDiskPrefixCache private constructor(
    private val cacheDir: File,
    private var maxCacheBytes: Long,
    private var maxPerArchiveBytes: Long,
) {
    data class CachedArchiveInfo(
        val key: String,
        val name: String,
        val cachedBytes: Long,
        val totalBytes: Long,
        val lastTouchedMs: Long,
    )

    private data class ParsedMeta(
        val committedLen: Long,
        val totalPackLen: Long,
        val archiveName: String,
    )

    companion object {
        private const val META_MAGIC = 0x375A5043 // "7ZPC"
        private const val MIN_META_SIZE = 28
        private const val MAX_META_SIZE = 4096
        private const val MAX_NAME_BYTES = 512
        private const val WRITE_BUFFER_BYTES = 64 * 1024
        private const val COMMIT_INTERVAL_BYTES = 512L * 1024L
        private const val ATIME_TOUCH_INTERVAL_MS = 10_000L

        private val instancesLock = Any()
        private val instances = HashMap<String, SolidDiskPrefixCache>()

        fun forDirectory(
            dir: File,
            maxCacheBytes: Long,
            maxPerArchiveBytes: Long = maxCacheBytes,
        ): SolidDiskPrefixCache? {
            if (maxCacheBytes <= 0L || maxPerArchiveBytes <= 0L) return null
            val canonical = runCatching {
                dir.mkdirs()
                if (!dir.exists() || !dir.isDirectory) return null
                dir.canonicalPath
            }.getOrNull() ?: return null

            return synchronized(instancesLock) {
                instances.getOrPut(canonical) {
                    SolidDiskPrefixCache(File(canonical), maxCacheBytes, maxPerArchiveBytes)
                }.also {
                    it.setMaxCacheBytes(maxCacheBytes)
                    it.setMaxPerArchiveBytes(maxPerArchiveBytes)
                }
            }
        }
    }

    fun setMaxCacheBytes(newMaxBytes: Long) {
        synchronized(lock) {
            maxCacheBytes = newMaxBytes.coerceAtLeast(0L)
            if (initialized) {
                evictIfNeededLocked()
            }
        }
    }
    fun setMaxPerArchiveBytes(newMaxBytes: Long) {
        synchronized(lock) {
            maxPerArchiveBytes = newMaxBytes.coerceAtLeast(0L)
        }
    }

    fun clear() {
        synchronized(lock) {
            val it = entries.entries.iterator()
            while (it.hasNext()) {
                val (_, rec) = it.next()
                runCatching { datFileFor(rec.key).delete() }
                runCatching { metaFileFor(rec.key).delete() }
                if (rec.activeUsers == 0 && !rec.isWriting) {
                    it.remove()
                } else {
                    rec.committedLen = 0L
                }
            }
            totalCommittedBytes = entries.values.sumOf { it.committedLen }
        }
    }

    private class EntryRecord(
        val key: String,
        var archiveName: String = "",
        var committedLen: Long = 0L,
        var totalPackLen: Long = 0L,
        var activeUsers: Int = 0,
        var isWriting: Boolean = false,
        var lastTouchedMs: Long = 0L,
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, EntryRecord>(32, 0.75f, true)
    private var totalCommittedBytes = 0L
    private var initialized = false

    private fun datFileFor(key: String): File = File(cacheDir, "$key.dat")
    private fun metaFileFor(key: String): File = File(cacheDir, "$key.meta")

    private fun computeKey(
        index: SevenZipIndex,
        folderIndex: Int,
        packStreamIdx: Int,
        packOffset: Long,
        packLength: Long,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun feed(str: String) {
            val bytes = str.toByteArray(Charsets.UTF_8)
            digest.update(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(bytes.size).array())
            digest.update(bytes)
        }
        feed(index.resolvedUrl)
        feed(index.archiveSize.toString())
        feed(index.eTag.orEmpty())
        feed(index.lastModified.orEmpty())
        feed("$folderIndex:$packStreamIdx:$packOffset:$packLength")
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun isHexHashFilename(name: String): Boolean {
        val stem = name.substringBeforeLast('.')
        return stem.length == 64 && stem.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }

    private fun extractDisplayName(
        index: SevenZipIndex,
        folderIndex: Int,
        explicitName: String?,
    ): String {
        val httpUrl = index.resolvedUrl.toHttpUrlOrNull()
        val urlSegment = httpUrl?.pathSegments?.lastOrNull { it.isNotEmpty() }.orEmpty()

        val rawName = explicitName?.trim()?.takeIf { it.isNotEmpty() }
            ?: httpUrl?.queryParameter("f")?.takeIf { it.isNotBlank() }
            ?: httpUrl?.fragment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: urlSegment.takeIf { it.isNotEmpty() && !isHexHashFilename(it) }
            ?: index.entries.firstOrNull { !it.isDir && !it.isAnti }?.filename
                ?.substringBefore('/')
                ?.substringBefore('\\')
                ?.takeIf { it.isNotBlank() }
            ?: urlSegment.ifEmpty { index.resolvedUrl }

        return if (index.folders.size > 1) {
            "$rawName (part ${folderIndex + 1})"
        } else {
            rawName
        }
    }

    private fun readMetaFile(metaFile: File): ParsedMeta? {
        if (!metaFile.isFile || metaFile.length() !in MIN_META_SIZE.toLong()..MAX_META_SIZE.toLong()) return null
        val bytes = runCatching { metaFile.readBytes() }.getOrNull() ?: return null
        if (bytes.size !in MIN_META_SIZE..MAX_META_SIZE) return null

        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val magic = bb.getInt(0)
        val committedLen = bb.getLong(4)
        val totalPackLen = bb.getLong(12)
        val nameLen = bb.getInt(20)
        if (magic != META_MAGIC || nameLen < 0 || 24 + nameLen + 4 != bytes.size) return null

        val storedCrc = bb.getInt(24 + nameLen)
        val calcCrc = CRC32().apply { update(bytes, 0, 24 + nameLen) }.value.toInt()
        if (calcCrc != storedCrc) return null
        if (totalPackLen < 0L || committedLen !in 0L..totalPackLen) return null

        val archiveName = String(bytes, 24, nameLen, Charsets.UTF_8)
        return ParsedMeta(committedLen, totalPackLen, archiveName)
    }

    private fun writeMetaFileAtomic(
        metaFile: File,
        committedLen: Long,
        totalPackLen: Long,
        archiveName: String,
    ): Boolean {
        val rawNameBytes = archiveName.toByteArray(Charsets.UTF_8)
        val nameBytes = if (rawNameBytes.size > MAX_NAME_BYTES) {
            rawNameBytes.copyOf(MAX_NAME_BYTES)
        } else {
            rawNameBytes
        }
        val totalSize = 24 + nameBytes.size + 4
        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(META_MAGIC)
        buf.putLong(committedLen)
        buf.putLong(totalPackLen)
        buf.putInt(nameBytes.size)
        buf.put(nameBytes)
        val crc = CRC32().apply { update(buf.array(), 0, 24 + nameBytes.size) }.value.toInt()
        buf.putInt(crc)

        val tmpFile = File(metaFile.parentFile, "${metaFile.name}.${randomUUID()}.tmp")
        return try {
            FileOutputStream(tmpFile).use { fos ->
                fos.write(buf.array())
                fos.flush()
                fos.fd.sync()
            }
            if (!tmpFile.renameTo(metaFile)) {
                metaFile.delete()
                if (!tmpFile.renameTo(metaFile)) {
                    tmpFile.delete()
                    return false
                }
            }
            true
        } catch (_: Throwable) {
            runCatching { tmpFile.delete() }
            false
        }
    }

    private fun ensureInitializedLocked() {
        if (initialized) return
        initialized = true
        val files = cacheDir.listFiles() ?: return

        val metaRecords = ArrayList<Pair<EntryRecord, Long>>()
        val validKeys = HashSet<String>()

        for (file in files) {
            val name = file.name
            if (name.endsWith(".tmp")) {
                runCatching { file.delete() }
                continue
            }
            if (!name.endsWith(".meta")) continue
            val key = name.removeSuffix(".meta")
            val parsed = readMetaFile(file)
            val datFile = datFileFor(key)
            if (parsed == null || !datFile.isFile) {
                runCatching { file.delete() }
                runCatching { datFile.delete() }
                continue
            }
            val (committedLen, totalPackLen, archiveName) = parsed
            if (committedLen <= 0L || datFile.length() < committedLen) {
                runCatching { file.delete() }
                runCatching { datFile.delete() }
                continue
            }
            if (datFile.length() > committedLen) {
                runCatching {
                    RandomAccessFile(datFile, "rw").use { it.setLength(committedLen) }
                }
            }
            validKeys.add(key)
            metaRecords.add(
                EntryRecord(
                    key = key,
                    archiveName = archiveName,
                    committedLen = committedLen,
                    totalPackLen = totalPackLen,
                    lastTouchedMs = file.lastModified(),
                ) to file.lastModified(),
            )
        }

        // Remove orphaned .dat files with no matching valid .meta
        for (file in files) {
            val name = file.name
            if (name.endsWith(".dat")) {
                val key = name.removeSuffix(".dat")
                if (key !in validKeys) {
                    runCatching { file.delete() }
                }
            }
        }

        metaRecords.sortBy { it.second }
        for ((rec, _) in metaRecords) {
            entries[rec.key] = rec
            totalCommittedBytes += rec.committedLen
        }
        evictIfNeededLocked()
    }

    private fun evictIfNeededLocked() {
        if (totalCommittedBytes <= maxCacheBytes) return
        val it = entries.entries.iterator()
        while (it.hasNext() && totalCommittedBytes > maxCacheBytes) {
            val (_, rec) = it.next()
            if (rec.activeUsers > 0 || rec.isWriting) continue
            runCatching { datFileFor(rec.key).delete() }
            runCatching { metaFileFor(rec.key).delete() }
            totalCommittedBytes = (totalCommittedBytes - rec.committedLen).coerceAtLeast(0L)
            it.remove()
        }
    }

    private fun touchLocked(rec: EntryRecord) {
        entries[rec.key] // promote in access-ordered LinkedHashMap
        val now = System.currentTimeMillis()
        if (now - rec.lastTouchedMs >= ATIME_TOUCH_INTERVAL_MS) {
            rec.lastTouchedMs = now
            runCatching { metaFileFor(rec.key).setLastModified(now) }
        }
    }

    fun openCachedPackSlice(
        index: SevenZipIndex,
        folderIndex: Int,
        packStreamIdx: Int,
        packOffset: Long,
        packLength: Long,
        client: OkHttpClient,
        headers: Headers,
        cancelSignal: SevenZipCancelSignal,
        streamCancelSignal: SevenZipCancelSignal,
        archiveName: String? = null,
    ): InputStream {
        if (packLength <= 0L) return ByteArrayInputStream(ByteArray(0))

        val key = computeKey(index, folderIndex, packStreamIdx, packOffset, packLength)
        val displayName = extractDisplayName(index, folderIndex, archiveName)
        val datFile = datFileFor(key)
        val metaFile = metaFileFor(key)

        val rec: EntryRecord
        val validPrefixLen: Long
        val acquireWriter: Boolean

        synchronized(lock) {
            ensureInitializedLocked()
            val existing = entries[key]
            rec = existing ?: EntryRecord(
                key = key,
                archiveName = displayName,
                totalPackLen = packLength,
            ).also {
                entries[key] = it
            }
            if (rec.archiveName.isEmpty() || (isHexHashFilename(rec.archiveName) && !isHexHashFilename(displayName))) {
                rec.archiveName = displayName
                if (rec.committedLen > 0L) {
                    writeMetaFileAtomic(metaFile, rec.committedLen, rec.totalPackLen, rec.archiveName)
                }
            }

            if (rec.totalPackLen != packLength) {
                if (rec.activeUsers == 0 && !rec.isWriting) {
                    totalCommittedBytes = (totalCommittedBytes - rec.committedLen).coerceAtLeast(0L)
                    rec.committedLen = 0L
                    rec.totalPackLen = packLength
                    runCatching { datFile.delete() }
                    runCatching { metaFile.delete() }
                }
            }

            val datLen = if (datFile.isFile) datFile.length() else 0L
            if (rec.committedLen > 0L && datLen < rec.committedLen) {
                totalCommittedBytes = (totalCommittedBytes - rec.committedLen).coerceAtLeast(0L)
                rec.committedLen = 0L
                runCatching { datFile.delete() }
                runCatching { metaFile.delete() }
            }

            validPrefixLen = rec.committedLen.coerceIn(0L, packLength)
            val maxAllowed = minOf(packLength, maxCacheBytes, maxPerArchiveBytes)
            acquireWriter = !rec.isWriting && validPrefixLen < maxAllowed
            if (acquireWriter) {
                rec.isWriting = true
            }
            rec.activeUsers++
            touchLocked(rec)
        }

        if (acquireWriter) {
            val truncatedOk = runCatching {
                cacheDir.mkdirs()
                if (datFile.exists() && datFile.length() != validPrefixLen) {
                    RandomAccessFile(datFile, "rw").use { it.setLength(validPrefixLen) }
                }
                true
            }.getOrDefault(false)

            if (!truncatedOk) {
                synchronized(lock) {
                    rec.isWriting = false
                }
                return DiskCachedPackInputStream(
                    rec = rec,
                    datFile = datFile,
                    metaFile = metaFile,
                    initialCommittedLen = validPrefixLen,
                    totalPackLen = packLength,
                    writerAcquired = false,
                    openRemoteTail = { tailOff, tailLen ->
                        openRemoteRangeStream(
                            url = index.resolvedUrl.toHttpUrl(),
                            totalSize = index.archiveSize,
                            offset = packOffset + tailOff,
                            length = tailLen,
                            client = client,
                            headers = headers,
                            cancelSignal = cancelSignal,
                            streamCancelSignal = streamCancelSignal,
                            expectedETag = index.eTag,
                            expectedLastModified = index.lastModified,
                        )
                    },
                )
            }
        }

        return DiskCachedPackInputStream(
            rec = rec,
            datFile = datFile,
            metaFile = metaFile,
            initialCommittedLen = validPrefixLen,
            totalPackLen = packLength,
            writerAcquired = acquireWriter,
            openRemoteTail = { tailOff, tailLen ->
                openRemoteRangeStream(
                    url = index.resolvedUrl.toHttpUrl(),
                    totalSize = index.archiveSize,
                    offset = packOffset + tailOff,
                    length = tailLen,
                    client = client,
                    headers = headers,
                    cancelSignal = cancelSignal,
                    streamCancelSignal = streamCancelSignal,
                    expectedETag = index.eTag,
                    expectedLastModified = index.lastModified,
                )
            },
        )
    }

    private fun commitProgress(
        rec: EntryRecord,
        metaFile: File,
        newCommittedLen: Long,
        totalPackLen: Long,
    ): Boolean {
        synchronized(lock) {
            if (newCommittedLen <= rec.committedLen) return true
            if (!writeMetaFileAtomic(metaFile, newCommittedLen, totalPackLen, rec.archiveName)) return false
            val delta = newCommittedLen - rec.committedLen
            rec.committedLen = newCommittedLen
            rec.totalPackLen = totalPackLen
            totalCommittedBytes += delta
            touchLocked(rec)
            evictIfNeededLocked()
            return true
        }
    }

    fun listCachedEntries(): List<CachedArchiveInfo> {
        synchronized(lock) {
            ensureInitializedLocked()
            return entries.values
                .filter { it.committedLen > 0L }
                .sortedByDescending { it.lastTouchedMs }
                .map { rec ->
                    CachedArchiveInfo(
                        key = rec.key,
                        name = rec.archiveName.ifEmpty { rec.key.take(12) },
                        cachedBytes = rec.committedLen,
                        totalBytes = rec.totalPackLen,
                        lastTouchedMs = rec.lastTouchedMs,
                    )
                }
        }
    }

    fun deleteKeys(keys: Set<String>): Int {
        if (keys.isEmpty()) return 0
        var deletedCount = 0
        synchronized(lock) {
            ensureInitializedLocked()
            for (key in keys) {
                val rec = entries[key] ?: continue
                if (rec.activeUsers > 0 || rec.isWriting) continue
                runCatching { datFileFor(key).delete() }
                runCatching { metaFileFor(key).delete() }
                totalCommittedBytes = (totalCommittedBytes - rec.committedLen).coerceAtLeast(0L)
                entries.remove(key)
                deletedCount++
            }
        }
        return deletedCount
    }

    private fun releaseStream(rec: EntryRecord, wasWriter: Boolean) {
        synchronized(lock) {
            if (wasWriter) {
                rec.isWriting = false
            }
            rec.activeUsers = (rec.activeUsers - 1).coerceAtLeast(0)
            if (rec.activeUsers == 0 && !rec.isWriting && rec.committedLen == 0L) {
                entries.remove(rec.key)
            }
            evictIfNeededLocked()
        }
    }

    private inner class DiskCachedPackInputStream(
        private val rec: EntryRecord,
        private val datFile: File,
        private val metaFile: File,
        initialCommittedLen: Long,
        private val totalPackLen: Long,
        private val writerAcquired: Boolean,
        private val openRemoteTail: (tailOffset: Long, tailLength: Long) -> InputStream,
    ) : InputStream() {
        private var streamOffset = 0L
        private var localPrefixStream: InputStream? = if (initialCommittedLen > 0L) {
            try {
                BufferedInputStream(
                    BoundedInputStream(FileInputStream(datFile), initialCommittedLen),
                    65536,
                )
            } catch (_: Throwable) {
                // Fallback to streaming from byte 0 if local file disappeared
                streamOffset = 0L
                null
            }
        } else {
            null
        }
        private val effectiveStartOffset = if (localPrefixStream != null) initialCommittedLen else 0L

        private var remoteTailStream: InputStream? = null
        private var remoteOpened = false
        private var closed = false

        private var writeEnabled = writerAcquired && effectiveStartOffset == initialCommittedLen
        private var datOut: FileOutputStream? = null
        private val writeBuf = if (writeEnabled) ByteArray(WRITE_BUFFER_BYTES) else ByteArray(0)
        private var writeBufPos = 0
        private var writtenFileLen = initialCommittedLen
        private var lastCommittedLen = initialCommittedLen

        private fun ensureRemoteTail(): InputStream? {
            if (remoteOpened) return remoteTailStream
            remoteOpened = true
            val tailLen = totalPackLen - streamOffset
            if (tailLen <= 0L) return null
            val tail = openRemoteTail(streamOffset, tailLen)
            remoteTailStream = tail
            return tail
        }

        private fun appendToCache(b: ByteArray, off: Int, len: Int) {
            if (!writeEnabled || len <= 0) return
            val maxAllowed = minOf(totalPackLen, maxCacheBytes, maxPerArchiveBytes)
            val remainingBudget = maxAllowed - writtenFileLen
            if (remainingBudget <= 0L) {
                flushAndCommit(force = true)
                writeEnabled = false
                closeDatOut()
                return
            }
            val toCache = minOf(len.toLong(), remainingBudget).toInt()
            try {
                val out = datOut ?: FileOutputStream(datFile, true).also { datOut = it }
                var srcOff = off
                var rem = toCache
                while (rem > 0) {
                    val space = writeBuf.size - writeBufPos
                    val chunk = minOf(rem, space)
                    System.arraycopy(b, srcOff, writeBuf, writeBufPos, chunk)
                    writeBufPos += chunk
                    srcOff += chunk
                    rem -= chunk
                    writtenFileLen += chunk
                    if (writeBufPos == writeBuf.size) {
                        out.write(writeBuf, 0, writeBufPos)
                        writeBufPos = 0
                    }
                }
                if (writtenFileLen - lastCommittedLen >= COMMIT_INTERVAL_BYTES || writtenFileLen >= maxAllowed) {
                    flushAndCommit(force = true)
                }
            } catch (_: Throwable) {
                writeEnabled = false
                writeBufPos = 0
                closeDatOut()
            }
        }

        private fun flushAndCommit(force: Boolean) {
            if (!writeEnabled) return
            val out = datOut ?: return
            if (!force && writtenFileLen <= lastCommittedLen) return
            try {
                if (writeBufPos > 0) {
                    out.write(writeBuf, 0, writeBufPos)
                    writeBufPos = 0
                }
                if (writtenFileLen > lastCommittedLen) {
                    out.flush()
                    out.fd.sync()
                    if (commitProgress(rec, metaFile, writtenFileLen, totalPackLen)) {
                        lastCommittedLen = writtenFileLen
                    } else {
                        writeEnabled = false
                        closeDatOut()
                    }
                }
            } catch (_: Throwable) {
                writeEnabled = false
                writeBufPos = 0
                closeDatOut()
            }
        }

        private fun closeDatOut() {
            val out = datOut
            datOut = null
            if (out != null) runCatching { out.close() }
        }

        override fun read(): Int {
            val b = ByteArray(1)
            val n = read(b, 0, 1)
            return if (n <= 0) -1 else b[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (streamOffset >= totalPackLen) return -1

            val prefix = localPrefixStream
            if (prefix != null) {
                val n = prefix.read(b, off, len)
                if (n > 0) {
                    streamOffset += n
                    return n
                }
                localPrefixStream = null
                runCatching { prefix.close() }
            }

            val tail = ensureRemoteTail() ?: return -1
            val maxRead = minOf(len.toLong(), totalPackLen - streamOffset).toInt()
            if (maxRead <= 0) return -1

            val n = tail.read(b, off, maxRead)
            if (n <= 0) {
                flushAndCommit(force = true)
                return -1
            }
            streamOffset += n
            appendToCache(b, off, n)
            if (streamOffset >= totalPackLen) {
                flushAndCommit(force = true)
            }
            return n
        }

        override fun close() {
            if (closed) return
            closed = true
            try {
                flushAndCommit(force = true)
            } finally {
                closeDatOut()
                localPrefixStream?.let { runCatching { it.close() } }
                localPrefixStream = null
                remoteTailStream?.let { runCatching { it.close() } }
                remoteTailStream = null
                releaseStream(rec, wasWriter = writerAcquired)
            }
        }
    }
}

internal class SevenZipSolidSessionPool(
    private val maxSessions: Int = 2,
    private val idleTtlMs: Long = 45_000L,
    private val maxCachedEntryBytes: Long = 16L * 1024L * 1024L,
    private val maxSessionCacheBytes: Long = 64L * 1024L * 1024L,
    cacheDir: File? = null,
    private val maxDiskCacheBytes: Long = DEFAULT_MAX_DISK_CACHE_BYTES,
    private val maxArchiveDiskCacheBytes: Long = DEFAULT_MAX_DISK_CACHE_BYTES,
) {
    private data class SessionKey(val url: String, val folderIndex: Int)

    private val diskCache: SolidDiskPrefixCache? =
        cacheDir?.let { SolidDiskPrefixCache.forDirectory(it, maxDiskCacheBytes, maxArchiveDiskCacheBytes) }

    fun setMaxDiskCacheBytes(maxBytes: Long) {
        diskCache?.setMaxCacheBytes(maxBytes)
    }

    fun setMaxArchiveDiskCacheBytes(maxBytes: Long) {
        diskCache?.setMaxPerArchiveBytes(maxBytes)
    }

    internal data class CachedSolidEntry(
        val key: String,
        val name: String,
        val cachedBytes: Long,
        val totalBytes: Long,
        val lastTouchedMs: Long,
    )

    fun listCachedEntries(): List<CachedSolidEntry> = diskCache?.listCachedEntries()?.map {
        CachedSolidEntry(
            key = it.key,
            name = it.name,
            cachedBytes = it.cachedBytes,
            totalBytes = it.totalBytes,
            lastTouchedMs = it.lastTouchedMs,
        )
    }.orEmpty()

    fun deleteCachedEntries(keys: Set<String>): Int = diskCache?.deleteKeys(keys) ?: 0

    fun clearDiskCache() {
        diskCache?.clear()
    }

    private inner class FolderSession(
        private val index: SevenZipIndex,
        private val folderIndex: Int,
        private val folderEntries: List<SevenZipEntry>,
    ) {
        private inner class Waiter(
            val targetListIdx: Int,
            val substreamIndex: Int,
            val cancelSignal: SevenZipCancelSignal,
            val shouldCacheSubstream: (SevenZipEntry) -> Boolean,
            val client: OkHttpClient,
            val headers: Headers,
            val password: String?,
            val maxDictionarySize: Long,
            val archiveName: String?,
        ) {
            var completed: Boolean = false
            var result: ByteArray? = null
            var error: Throwable? = null
        }

        private val stateLock = ReentrantLock()
        private val stateChanged = stateLock.newCondition()

        private var decodedStream: InputStream? = null
        private var nextListIdx = 0
        private var cachedBytesTotal = 0L
        private val spilloverCache = LinkedHashMap<Int, ByteArray>(16, 0.75f, true)
        private val scratch = ByteArray(65536)

        private val pendingWaiters = ArrayList<Waiter>()
        private var pumpRunning = false
        private var sessionClosed = false

        @Volatile
        private var currentAttemptCancelSignal: SevenZipCancelSignal? = null

        @Volatile
        var lastUsedMs: Long = SystemClock.elapsedRealtime()
            private set

        fun extract(
            target: SevenZipEntry,
            shouldCacheSubstream: (SevenZipEntry) -> Boolean,
            client: OkHttpClient,
            headers: Headers,
            cancelSignal: SevenZipCancelSignal,
            password: String? = null,
            maxDictionarySize: Long = DEFAULT_MAX_DICTIONARY_SIZE,
            archiveName: String? = null,
        ): ByteArray {
            lastUsedMs = SystemClock.elapsedRealtime()
            cancelSignal.checkCanceled()

            val targetListIdx = folderEntries.indexOfFirst {
                it.substreamIndexInFolder == target.substreamIndexInFolder
            }
            require(targetListIdx >= 0) {
                "7z substream ${target.substreamIndexInFolder} not found in folder #$folderIndex"
            }

            val waiter: Waiter
            var becomePump: Boolean

            stateLock.withLock {
                if (sessionClosed) {
                    throw IOException("Solid 7z session closed")
                }
                spilloverCache[target.substreamIndexInFolder]?.let { return it }

                waiter = Waiter(
                    targetListIdx = targetListIdx,
                    substreamIndex = target.substreamIndexInFolder,
                    cancelSignal = cancelSignal,
                    shouldCacheSubstream = shouldCacheSubstream,
                    client = client,
                    headers = headers,
                    password = password,
                    maxDictionarySize = maxDictionarySize,
                    archiveName = archiveName,
                )
                pendingWaiters.add(waiter)
                stateChanged.signalAll()

                if (!pumpRunning) {
                    pumpRunning = true
                    becomePump = true
                } else {
                    becomePump = false
                }
            }

            while (true) {
                if (becomePump) {
                    runPump(waiter)
                    break
                }

                var takeOverPump = false
                stateLock.withLock {
                    while (!waiter.completed) {
                        if (waiter.cancelSignal.isCanceled) {
                            pendingWaiters.remove(waiter)
                            if (pendingWaiters.isEmpty() || pendingWaiters.all { it.cancelSignal.isCanceled }) {
                                currentAttemptCancelSignal?.cancel()
                            }
                            stateChanged.signalAll()
                            throw IOException("Canceled")
                        }
                        if (sessionClosed) {
                            pendingWaiters.remove(waiter)
                            throw IOException("Solid 7z session closed")
                        }
                        if (!pumpRunning) {
                            pumpRunning = true
                            takeOverPump = true
                            break
                        }
                        stateChanged.await(50L, TimeUnit.MILLISECONDS)
                    }
                }
                if (takeOverPump) {
                    becomePump = true
                } else {
                    break
                }
            }

            waiter.result?.let { return it }
            throw waiter.error ?: IOException("Failed to extract solid 7z entry '${target.filename}'")
        }

        private fun pruneCanceledWaitersLocked() {
            if (pendingWaiters.isEmpty()) return
            var removedAny = false
            val it = pendingWaiters.iterator()
            while (it.hasNext()) {
                val w = it.next()
                if (w.cancelSignal.isCanceled) {
                    w.error = IOException("Canceled")
                    w.completed = true
                    it.remove()
                    removedAny = true
                }
            }
            if (removedAny) {
                stateChanged.signalAll()
            }
        }

        private fun runPump(ownerWaiter: Waiter? = null) {
            var reusedStream: Boolean
            try {
                while (true) {
                    val activeParams: Waiter
                    val minTargetIdx: Int

                    stateLock.withLock {
                        pruneCanceledWaitersLocked()
                        if (sessionClosed || pendingWaiters.isEmpty()) {
                            return
                        }
                        activeParams = pendingWaiters.first()
                        minTargetIdx = pendingWaiters.minOf { it.targetListIdx }
                    }

                    if (decodedStream == null || nextListIdx > minTargetIdx) {
                        closeStream()
                        nextListIdx = 0
                        reusedStream = false
                    } else {
                        reusedStream = true
                    }

                    val attemptCancelSignal = SevenZipCancelSignal {
                        stateLock.withLock {
                            sessionClosed || (pendingWaiters.isNotEmpty() && pendingWaiters.all { it.cancelSignal.isCanceled })
                        }
                    }
                    currentAttemptCancelSignal = attemptCancelSignal

                    try {
                        val stream = decodedStream ?: openFreshStream(
                            client = activeParams.client,
                            headers = activeParams.headers,
                            attemptCancelSignal = attemptCancelSignal,
                            password = activeParams.password,
                            maxDictionarySize = activeParams.maxDictionarySize,
                            archiveName = activeParams.archiveName,
                        ).also { decodedStream = it }

                        while (true) {
                            val curIdx = nextListIdx
                            val waitersForCur: List<Waiter>
                            val maxTargetIdx: Int
                            val stepParams: Waiter

                            stateLock.withLock {
                                pruneCanceledWaitersLocked()
                                if (sessionClosed || pendingWaiters.isEmpty()) {
                                    return
                                }
                                maxTargetIdx = pendingWaiters.maxOf { it.targetListIdx }
                                if (curIdx > maxTargetIdx) {
                                    waitersForCur = emptyList()
                                    stepParams = pendingWaiters.first()
                                } else {
                                    waitersForCur = pendingWaiters.filter { it.targetListIdx == curIdx }
                                    stepParams = waitersForCur.firstOrNull() ?: pendingWaiters.first()
                                }
                            }

                            if (curIdx > maxTargetIdx || curIdx >= folderEntries.size) {
                                break
                            }

                            val entry = folderEntries[curIdx]
                            if (waitersForCur.isNotEmpty()) {
                                val bytes = readEntryVerified(stream, entry, attemptCancelSignal)
                                stateLock.withLock {
                                    val allMatching = pendingWaiters.filter { it.targetListIdx == curIdx }
                                    for (i in allMatching.indices) {
                                        val w = allMatching[i]
                                        w.result = if (i == 0) bytes else bytes.copyOf()
                                        w.completed = true
                                    }
                                    pendingWaiters.removeAll(allMatching.toSet())
                                    if (bytes.size <= maxCachedEntryBytes) {
                                        putSpilloverLocked(entry.substreamIndexInFolder, bytes)
                                    }
                                    stateChanged.signalAll()
                                }
                            } else {
                                val isNearTarget = (maxTargetIdx - curIdx) <= SOLID_LOOKBEHIND_CACHE_WINDOW
                                if (isNearTarget &&
                                    stepParams.shouldCacheSubstream(entry) &&
                                    entry.unpackSize <= maxCachedEntryBytes
                                ) {
                                    val bytes = readEntryVerified(stream, entry, attemptCancelSignal)
                                    stateLock.withLock {
                                        val lateWaiters = pendingWaiters.filter { it.targetListIdx == curIdx }
                                        if (lateWaiters.isNotEmpty()) {
                                            for (i in lateWaiters.indices) {
                                                val w = lateWaiters[i]
                                                w.result = if (i == 0) bytes else bytes.copyOf()
                                                w.completed = true
                                            }
                                            pendingWaiters.removeAll(lateWaiters.toSet())
                                            stateChanged.signalAll()
                                        } else {
                                            putSpilloverLocked(entry.substreamIndexInFolder, bytes)
                                        }
                                    }
                                } else {
                                    skipEntryVerified(stream, entry, scratch, attemptCancelSignal)
                                }
                            }

                            nextListIdx = curIdx + 1
                            lastUsedMs = SystemClock.elapsedRealtime()
                            if (nextListIdx >= folderEntries.size) {
                                closeStream()
                                break
                            }
                            val shouldHandOff = stateLock.withLock {
                                ownerWaiter != null &&
                                    (ownerWaiter.completed || ownerWaiter.cancelSignal.isCanceled) &&
                                    pendingWaiters.isNotEmpty()
                            }
                            if (shouldHandOff) {
                                return
                            }
                        }
                    } catch (t: Throwable) {
                        closeStream()
                        nextListIdx = 0
                        if (t is Error) {
                            stateLock.withLock {
                                for (w in pendingWaiters) {
                                    w.error = t
                                    w.completed = true
                                }
                                pendingWaiters.clear()
                                stateChanged.signalAll()
                            }
                            throw t
                        }
                        val allCanceledOrClosed = stateLock.withLock {
                            pruneCanceledWaitersLocked()
                            sessionClosed || pendingWaiters.isEmpty()
                        }
                        if (allCanceledOrClosed) {
                            return
                        }
                        if (!reusedStream) {
                            stateLock.withLock {
                                for (w in pendingWaiters) {
                                    w.error = t
                                    w.completed = true
                                }
                                pendingWaiters.clear()
                                stateChanged.signalAll()
                            }
                            return
                        }
                    } finally {
                        currentAttemptCancelSignal = null
                    }
                }
            } finally {
                stateLock.withLock {
                    pumpRunning = false
                    if (sessionClosed) {
                        closeStream()
                    }
                    stateChanged.signalAll()
                }
            }
        }

        private fun openFreshStream(
            client: OkHttpClient,
            headers: Headers,
            attemptCancelSignal: SevenZipCancelSignal,
            password: String?,
            maxDictionarySize: Long,
            archiveName: String?,
        ): InputStream {
            val packInfo = index.packInfo
                ?: throw IllegalStateException("Cannot extract 7z folder #$folderIndex: missing PackInfo")
            val folder = index.folders[folderIndex]
            val url = index.resolvedUrl.toHttpUrl()
            val activeDiskCache = if (folder.numUnpackStreams > 1) diskCache else null

            return openFolderDecodedStream(
                folder = folder,
                packInfo = packInfo,
                openPackSlice = { packStreamIdx, off, len ->
                    activeDiskCache?.openCachedPackSlice(
                        index = index,
                        folderIndex = folderIndex,
                        packStreamIdx = packStreamIdx,
                        packOffset = off,
                        packLength = len,
                        client = client,
                        headers = headers,
                        cancelSignal = attemptCancelSignal,
                        streamCancelSignal = attemptCancelSignal,
                        archiveName = archiveName,
                    )
                        ?: openRemoteRangeStream(
                            url = url,
                            totalSize = index.archiveSize,
                            offset = off,
                            length = len,
                            client = client,
                            headers = headers,
                            cancelSignal = attemptCancelSignal,
                            streamCancelSignal = attemptCancelSignal,
                            expectedETag = index.eTag,
                            expectedLastModified = index.lastModified,
                        )
                },
                password = password,
                maxDictionarySize = maxDictionarySize,
            )
        }

        private fun putSpilloverLocked(substreamIndex: Int, data: ByteArray) {
            spilloverCache.remove(substreamIndex)?.let { cachedBytesTotal -= it.size }
            while (cachedBytesTotal + data.size > maxSessionCacheBytes && spilloverCache.isNotEmpty()) {
                val eldestKey = spilloverCache.keys.first()
                spilloverCache.remove(eldestKey)?.let { cachedBytesTotal -= it.size }
            }
            if (data.size <= maxSessionCacheBytes) {
                spilloverCache[substreamIndex] = data
                cachedBytesTotal += data.size
            }
        }

        private fun closeStream() {
            val s = decodedStream
            decodedStream = null
            if (s != null) runCatching { s.close() }
        }

        fun close() {
            val closeNow: Boolean
            stateLock.withLock {
                sessionClosed = true
                spilloverCache.clear()
                cachedBytesTotal = 0L
                for (w in pendingWaiters) {
                    w.error = IOException("Solid 7z session closed")
                    w.completed = true
                }
                pendingWaiters.clear()
                stateChanged.signalAll()
                closeNow = !pumpRunning
            }
            currentAttemptCancelSignal?.cancel()
            if (closeNow) {
                closeStream()
            }
        }
    }

    private val sessions = LinkedHashMap<SessionKey, FolderSession>(maxSessions + 1, 0.75f, true)

    fun extract(
        index: SevenZipIndex,
        entry: SevenZipEntry,
        shouldCacheSubstream: (SevenZipEntry) -> Boolean,
        client: OkHttpClient,
        headers: Headers,
        cancelSignal: SevenZipCancelSignal,
        password: String? = null,
        maxDictionarySize: Long = DEFAULT_MAX_DICTIONARY_SIZE,
        archiveName: String? = null,
    ): ByteArray {
        val key = SessionKey(index.resolvedUrl, entry.folderIndex)
        val evicted = mutableListOf<FolderSession>()
        val session = synchronized(sessions) {
            val now = SystemClock.elapsedRealtime()
            val it = sessions.entries.iterator()
            while (it.hasNext()) {
                val (k, s) = it.next()
                if (k != key && now - s.lastUsedMs > idleTtlMs) {
                    evicted.add(s)
                    it.remove()
                }
            }
            sessions.getOrPut(key) {
                val folderEntries = index.entriesByFolder[entry.folderIndex].orEmpty()
                FolderSession(index, entry.folderIndex, folderEntries)
            }.also {
                while (sessions.size > maxSessions) {
                    val eldestKey = sessions.keys.firstOrNull { k -> k != key } ?: break
                    sessions.remove(eldestKey)?.let(evicted::add)
                }
            }
        }
        evicted.forEach { it.close() }

        return session.extract(
            target = entry,
            shouldCacheSubstream = shouldCacheSubstream,
            client = client,
            headers = headers,
            cancelSignal = cancelSignal,
            password = password,
            maxDictionarySize = maxDictionarySize,
            archiveName = archiveName,
        )
    }
}
