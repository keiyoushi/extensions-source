package eu.kanade.tachiyomi.multisrc.kemono.rar

import eu.kanade.tachiyomi.multisrc.kemono.RarChainEntry
import eu.kanade.tachiyomi.multisrc.kemono.RarImageRequest
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import okio.BufferedSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.CRC32
import kotlin.concurrent.withLock

private val NO_STORE_CACHE_CONTROL = CacheControl.Builder().noStore().build()

class CancelSignal {
    @Volatile
    private var cancelled = false

    @Volatile
    private var activeCall: Call? = null

    val isCancelled: Boolean
        get() = cancelled

    fun attach(call: Call) {
        activeCall = call
        if (cancelled) call.cancel()
    }

    fun detach(call: Call) {
        if (activeCall === call) activeCall = null
    }

    fun cancel() {
        cancelled = true
        activeCall?.cancel()
    }
}

class UnifiedRarDecompressor(
    private val maxDictionarySize: Long = 256L * 1024L * 1024L,
) {
    private var activeDecoder: RarStreamDecoder? = null
    private var activeDecoderKey: Int = 0
    private var activeDictSize: Int = -1

    private fun obtainDecoder(
        decoderKey: Int,
        dictSize: Int,
        isSolid: Boolean,
        factory: () -> RarStreamDecoder,
    ): RarStreamDecoder {
        val existing = activeDecoder
        if (existing != null && activeDecoderKey == decoderKey && (isSolid || activeDictSize == dictSize)) {
            if (isSolid && dictSize > activeDictSize) {
                existing.ensureWindowSize(dictSize, maxDictionarySize)
                activeDictSize = dictSize
            }
            return existing
        }
        return factory().also {
            activeDecoder = it
            activeDecoderKey = decoderKey
            activeDictSize = dictSize
        }
    }

    fun decodeEntry(
        entry: RarChainEntry,
        packedInput: InputStream,
        out: OutputStream,
        password: String? = null,
    ): Long {
        var hmacKey: ByteArray? = null
        val payloadStream: InputStream = if (entry.encryption != null) {
            val (decrypted, hKey) = RarCrypto.wrapEncryptedStream(packedInput, entry.encryption, password)
            hmacKey = hKey
            decrypted
        } else {
            packedInput
        }

        val crc = CRC32()
        val hashingOut = object : OutputStream() {
            override fun write(b: Int) {
                crc.update(b)
                out.write(b)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                if (len > 0) {
                    crc.update(b, off, len)
                    out.write(b, off, len)
                }
            }

            override fun flush() = out.flush()
        }

        val normMethod = if (entry.format == RarFormat.RAR5) entry.method else entry.method - 0x30
        val written: Long = if (normMethod == 0) {
            payloadStream.copyRarStoredStream(
                packedSize = entry.packedSize,
                unpackedSize = entry.unpackSize,
                isEncrypted = entry.isEncrypted,
                formatLabel = "RAR4",
            ) { buf, off, len ->
                hashingOut.write(buf, off, len)
            }
        } else {
            when (entry.format) {
                RarFormat.RAR5 -> {
                    require(entry.unpackVersion == 50 || entry.unpackVersion == 70) {
                        "Unsupported RAR5 compression version: ${entry.unpackVersion}"
                    }
                    val dec = obtainDecoder(1, entry.dictSize, entry.isSolid) {
                        Rar5Decoder(entry.dictSize, maxDictionarySize)
                    }
                    dec.decodeEntryStream(
                        packedInput = payloadStream,
                        packedSize = entry.packedSize,
                        unpackedSize = entry.unpackSize,
                        method = entry.method,
                        isSolid = entry.isSolid,
                        isEncrypted = entry.isEncrypted,
                        out = hashingOut,
                        extraDist = entry.unpackVersion == 70,
                    )
                }
                RarFormat.RAR15 -> {
                    if (entry.unpackVersion !in intArrayOf(10, 13, 15)) {
                        throw UnsupportedOperationException("Unsupported RAR4 unpack version: ${entry.unpackVersion}")
                    }
                    val dec = obtainDecoder(2, entry.dictSize, entry.isSolid) {
                        Rar15Decoder()
                    }
                    dec.decodeEntryStream(
                        packedInput = payloadStream,
                        packedSize = entry.packedSize,
                        unpackedSize = entry.unpackSize,
                        method = entry.method,
                        isSolid = entry.isSolid,
                        isEncrypted = entry.isEncrypted,
                        out = hashingOut,
                    )
                }
                RarFormat.RAR20 -> {
                    if (entry.unpackVersion !in intArrayOf(20, 26)) {
                        throw UnsupportedOperationException("Unsupported RAR4 unpack version: ${entry.unpackVersion}")
                    }
                    val dec = obtainDecoder(3, entry.dictSize, entry.isSolid) {
                        Rar20Decoder(entry.dictSize, maxDictionarySize)
                    }
                    dec.decodeEntryStream(
                        packedInput = payloadStream,
                        packedSize = entry.packedSize,
                        unpackedSize = entry.unpackSize,
                        method = entry.method,
                        isSolid = entry.isSolid,
                        isEncrypted = entry.isEncrypted,
                        out = hashingOut,
                    )
                }
                RarFormat.RAR4 -> {
                    if (entry.unpackVersion !in intArrayOf(29, 36)) {
                        throw UnsupportedOperationException("Unsupported RAR4 unpack version: ${entry.unpackVersion}")
                    }
                    val dec = obtainDecoder(4, entry.dictSize, entry.isSolid) {
                        val ppmCapMB = (maxDictionarySize ushr 20).toInt().coerceIn(1, 256)
                        Rar29Decoder(
                            dictSize = entry.dictSize,
                            maxDictionarySize = maxDictionarySize,
                            ppmEngine = Rar29PpmDecoder(maxMemoryMB = ppmCapMB),
                        )
                    }
                    dec.decodeEntryStream(
                        packedInput = payloadStream,
                        packedSize = entry.packedSize,
                        unpackedSize = entry.unpackSize,
                        method = entry.method,
                        isSolid = entry.isSolid,
                        isEncrypted = entry.isEncrypted,
                        out = hashingOut,
                    )
                }
            }
        }

        hashingOut.flush()

        if (entry.dataCrc32 != null) {
            val actualPlainCrc = crc.value.toInt()
            val actualCheck = if (hmacKey != null) {
                RarCrypto.computeRar5HmacCrc32(hmacKey, actualPlainCrc)
            } else {
                actualPlainCrc
            }
            require(actualCheck == entry.dataCrc32) {
                "CRC32 checksum mismatch at headerPos=${entry.headerPos} " +
                    "(expected=0x${Integer.toHexString(entry.dataCrc32)}, actual=0x${Integer.toHexString(actualCheck)})"
            }
        }

        return written
    }
}

class OkHttpRangeSeeker(
    val url: String,
    private val client: OkHttpClient,
    private val headers: Headers = Headers.headersOf(),
    val size: Long,
    var readAheadBytes: Int = 2 * 1024,
    localFile: java.io.File? = null,
    private val cancelSignal: CancelSignal? = null,
    initialBuf: ByteArray = ByteArray(0),
) : InputStream() {

    var pos: Long = 0L
        private set

    private var buf: ByteArray = initialBuf
    private var bufStart: Long = 0L
    private val raf: java.io.RandomAccessFile? = localFile?.let { java.io.RandomAccessFile(it, "r") }

    companion object {
        private const val INITIAL_PROBE_BYTES = 4 * 1024
        private const val SMALL_ARCHIVE_THRESHOLD = 256 * 1024L

        fun create(
            url: String,
            client: OkHttpClient,
            headers: Headers = Headers.headersOf(),
            readAheadBytes: Int = 2 * 1024,
            cancelSignal: CancelSignal? = null,
        ): OkHttpRangeSeeker {
            if (cancelSignal?.isCancelled == true) throw IOException("Canceled")

            fun executeProbe(rangeHeader: String): Triple<String, Long, ByteArray> {
                val rangeReq = Request.Builder()
                    .url(url)
                    .headers(headers)
                    .header("Range", rangeHeader)
                    .header("Accept-Encoding", "identity")
                    .cacheControl(NO_STORE_CACHE_CONTROL)
                    .get()
                    .build()

                val call = client.newCall(rangeReq)
                cancelSignal?.attach(call)
                try {
                    call.execute().use { resp ->
                        val resolvedUrl = resp.request.url.toString()
                        val contentType = resp.header("Content-Type").orEmpty()
                        if (contentType.contains("text/html", ignoreCase = true)) {
                            throw IOException("Server returned HTML instead of binary archive")
                        }

                        return when (resp.code) {
                            206 -> {
                                val contentRange = resp.header("Content-Range").orEmpty()
                                val size = contentRange.substringAfterLast('/', "").toLongOrNull() ?: -1L
                                require(size > 0L) { "Could not determine remote RAR size from $resolvedUrl" }
                                Triple(resolvedUrl, size, resp.body.bytes())
                            }
                            200 -> {
                                val cl = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                                if (cl in 1L..SMALL_ARCHIVE_THRESHOLD) {
                                    val bytes = resp.body.bytes()
                                    Triple(resolvedUrl, bytes.size.toLong(), bytes)
                                } else {
                                    throw Exception("This link doesn't support rar/zip range parse")
                                }
                            }
                            416 -> throw RangeNotSatisfiableException()
                            else -> throw Exception("Range probe failed: HTTP ${resp.code}")
                        }
                    }
                } finally {
                    cancelSignal?.detach(call)
                }
            }

            // Single initial probe reads signature + main header + first file header in 1 round-trip.
            val (resolvedUrl, size, initialBytes) = try {
                executeProbe("bytes=0-${INITIAL_PROBE_BYTES - 1}")
            } catch (_: RangeNotSatisfiableException) {
                executeProbe("bytes=0-0")
            }

            val effectiveReadAhead = if (size in 1L..SMALL_ARCHIVE_THRESHOLD) {
                size.toInt()
            } else {
                readAheadBytes
            }

            return OkHttpRangeSeeker(
                url = resolvedUrl,
                client = client,
                headers = headers,
                size = size,
                readAheadBytes = effectiveReadAhead,
                cancelSignal = cancelSignal,
                initialBuf = initialBytes,
            )
        }

        private class RangeNotSatisfiableException : IOException()
    }

    fun fetchRange(start: Long, end: Long): ByteArray {
        if (cancelSignal?.isCancelled == true) throw IOException("Canceled")
        val s = maxOf(0L, start)
        val e = minOf(size - 1L, end)
        if (s > e) throw EOFException("Requested range out of bounds: $s..$e (size=$size)")
        val expectedLen = e - s + 1L
        require(expectedLen <= Int.MAX_VALUE.toLong()) { "Range exceeds 2 GB ($expectedLen bytes)" }

        val rangeHeader = "bytes=$s-$e"
        val req = Request.Builder()
            .url(url)
            .headers(headers)
            .header("Range", rangeHeader)
            .header("Accept-Encoding", "identity")
            .cacheControl(NO_STORE_CACHE_CONTROL)
            .get()
            .build()

        val call = client.newCall(req)
        cancelSignal?.attach(call)
        try {
            call.execute().use { resp ->
                val contentType = resp.header("Content-Type").orEmpty()
                if (contentType.contains("text/html", ignoreCase = true)) {
                    throw IOException("Server returned HTML instead of binary range ($rangeHeader)")
                }
                if (resp.code == 200 && (s > 0L || expectedLen < size)) {
                    throw IOException("Server ignored Range header (HTTP 200 instead of 206)")
                }
                if (resp.code != 206 && resp.code != 200) {
                    throw IOException("Unexpected HTTP ${resp.code} for $rangeHeader")
                }
                return resp.body.bytes()
            }
        } finally {
            cancelSignal?.detach(call)
        }
    }

    fun readAt(offset: Long, dest: ByteArray, destOff: Int, len: Int, maxEnd: Long = size - 1L): Int {
        if (len == 0) return 0
        if (cancelSignal?.isCancelled == true) throw IOException("Canceled")
        val effectiveEnd = minOf(size - 1L, maxEnd)
        if (offset > effectiveEnd) return 0

        if (raf != null) {
            val maxAvail = (effectiveEnd - offset + 1L).coerceAtMost(len.toLong()).toInt()
            synchronized(raf) {
                raf.seek(offset)
                return raf.read(dest, destOff, maxAvail).coerceAtLeast(0)
            }
        }

        val bufEnd = bufStart + buf.size
        if (offset in bufStart..<bufEnd) {
            val innerOff = (offset - bufStart).toInt()
            val maxAvail = minOf(
                buf.size - innerOff,
                (effectiveEnd - offset + 1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            )
            if (maxAvail > 0) {
                val toCopy = minOf(len, maxAvail)
                System.arraycopy(buf, innerOff, dest, destOff, toCopy)
                return toCopy
            }
        }

        val windowLen = maxOf(len.toLong(), readAheadBytes.toLong())
        val fetchEnd = minOf(effectiveEnd, offset + windowLen - 1L)
        val data = fetchRange(offset, fetchEnd)
        if (data.isEmpty()) return 0

        buf = data
        bufStart = offset

        val toCopy = minOf(len, data.size)
        System.arraycopy(data, 0, dest, destOff, toCopy)
        return toCopy
    }

    fun seek(offset: Long) {
        require(offset >= 0L) { "Negative seek position: $offset" }
        pos = offset
    }

    override fun read(): Int {
        val single = ByteArray(1)
        val n = read(single, 0, 1)
        return if (n <= 0) -1 else single[0].toInt() and 0xFF
    }

    override fun close() {
        cancelSignal?.cancel()
        raf?.close()
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (pos >= size) return -1
        val n = readAt(pos, b, off, len)
        if (n <= 0) return -1
        pos += n
        return n
    }
}

private fun readUShortLE(buf: ByteArray, off: Int): Int = (buf[off].toInt() and 0xFF) or ((buf[off + 1].toInt() and 0xFF) shl 8)

private fun readIntLE(buf: ByteArray, off: Int): Int = (buf[off].toInt() and 0xFF) or
    ((buf[off + 1].toInt() and 0xFF) shl 8) or
    ((buf[off + 2].toInt() and 0xFF) shl 16) or
    ((buf[off + 3].toInt() and 0xFF) shl 24)

private fun readExact(input: InputStream, length: Int): ByteArray {
    if (length == 0) return ByteArray(0)
    val out = ByteArray(length)
    var offset = 0
    while (offset < length) {
        val n = input.read(out, offset, length - offset)
        if (n <= 0) throw EOFException("Unexpected EOF (wanted $length bytes, got $offset)")
        offset += n
    }
    return out
}

private fun readRar5Vint(input: InputStream): Pair<Long, Int> {
    var value = 0L
    for (i in 0 until 10) {
        val b = input.read()
        if (b == -1) throw EOFException("Unexpected EOF while reading RAR5 vint")
        value = value or ((b and 0x7F).toLong() shl (7 * i))
        if ((b and 0x80) == 0) {
            return Pair(value, i + 1)
        }
    }
    throw IllegalStateException("RAR5 vint overflow")
}

private fun readRar5VintFromArray(buf: ByteArray, start: Int, limit: Int = buf.size): Pair<Long, Int>? {
    var value = 0L
    var idx = start
    for (i in 0 until 10) {
        if (idx >= limit) return null
        val b = buf[idx++].toInt() and 0xFF
        value = value or ((b and 0x7F).toLong() shl (7 * i))
        if ((b and 0x80) == 0) {
            return Pair(value, i + 1)
        }
    }
    return null
}

private fun decodeRar4Filename(raw: ByteArray, isUnicode: Boolean): String {
    if (!isUnicode) return raw.toString(Charsets.UTF_8)

    val nullIdx = raw.indexOf(0.toByte())
    if (nullIdx == -1) return raw.toString(Charsets.UTF_8)

    val asciiFallback = raw.copyOfRange(0, nullIdx)
    val enc = raw.copyOfRange(nullIdx + 1, raw.size)
    if (enc.isEmpty()) return asciiFallback.toString(Charsets.UTF_8)

    return runCatching {
        val out = StringBuilder()
        var encPos = 0
        var asciiPos = 0
        val highByte = enc[encPos++].toInt() and 0xFF
        var flags = 0
        var flagBits = 0

        while (encPos < enc.size) {
            if (flagBits == 0) {
                flags = enc[encPos++].toInt() and 0xFF
                flagBits = 8
            }
            val mode = (flags ushr 6) and 0x03
            flags = (flags shl 2) and 0xFF
            flagBits -= 2

            when (mode) {
                0 -> {
                    if (encPos >= enc.size) break
                    val low = enc[encPos++].toInt() and 0xFF
                    out.append(low.toChar())
                    asciiPos++
                }
                1 -> {
                    if (encPos >= enc.size) break
                    val low = enc[encPos++].toInt() and 0xFF
                    out.append(((highByte shl 8) or low).toChar())
                    asciiPos++
                }
                2 -> {
                    if (encPos + 1 >= enc.size) break
                    val low = enc[encPos++].toInt() and 0xFF
                    val high = enc[encPos++].toInt() and 0xFF
                    out.append(((high shl 8) or low).toChar())
                    asciiPos++
                }
                3 -> {
                    if (encPos >= enc.size) break
                    val lenByte = enc[encPos++].toInt() and 0xFF
                    val runLen = (lenByte and 0x7F) + 2
                    if ((lenByte and 0x80) != 0) {
                        if (encPos >= enc.size) break
                        val correction = enc[encPos++].toInt() and 0xFF
                        repeat(runLen) {
                            if (asciiPos < asciiFallback.size) {
                                val low = (asciiFallback[asciiPos++].toInt() + correction) and 0xFF
                                out.append(((highByte shl 8) or low).toChar())
                            }
                        }
                    } else {
                        repeat(runLen) {
                            if (asciiPos < asciiFallback.size) {
                                val low = asciiFallback[asciiPos++].toInt() and 0xFF
                                out.append(low.toChar())
                            }
                        }
                    }
                }
            }
        }
        out.toString()
    }.getOrElse {
        asciiFallback.toString(Charsets.UTF_8)
    }
}

private class CachedRar5Header(
    val fullHeaderLen: Long,
    val headerBody: ByteArray,
)

private fun parseRar5QuickOpenOffset(
    mainHeaderBody: ByteArray,
    extraSize: Long,
    mainHeaderPos: Long,
): Long? {
    if (extraSize <= 0L || extraSize > mainHeaderBody.size.toLong()) return null
    val extraStart = mainHeaderBody.size - extraSize.toInt()
    val er = ByteArrayInputStream(mainHeaderBody, extraStart, extraSize.toInt())
    while (er.available() > 0) {
        val (recSize, _) = readRar5Vint(er)
        if (recSize <= 0L || recSize > er.available()) break
        val recBytes = readExact(er, recSize.toInt())
        val rr = ByteArrayInputStream(recBytes)
        val (recType, _) = readRar5Vint(rr)
        if (recType == 0x01L) { // Locator extra record
            val (locFlags, _) = readRar5Vint(rr)
            if ((locFlags and 0x0001L) != 0L) {
                val (qoOffset, _) = readRar5Vint(rr)
                if (qoOffset > 0L) return mainHeaderPos + qoOffset
            }
        }
    }
    return null
}

private fun tryLoadRar5QuickOpen(
    seeker: OkHttpRangeSeeker,
    qoHeaderPos: Long,
): Map<Long, CachedRar5Header> {
    val prevReadAhead = seeker.readAheadBytes
    return try {
        val tailRemaining = seeker.size - qoHeaderPos
        if (tailRemaining > 0L) {
            seeker.readAheadBytes = minOf(tailRemaining, 256L * 1024L)
                .toInt()
                .coerceAtLeast(prevReadAhead)
        }

        seeker.seek(qoHeaderPos)
        readExact(seeker, 4) // Header CRC32
        val (qoHdrSize, qoVintLen) = readRar5Vint(seeker)
        if (qoHdrSize !in 1L..2L * 1024L * 1024L) return emptyMap()
        val qoHdrBody = readExact(seeker, qoHdrSize.toInt())
        val qoFullHdrLen = 4L + qoVintLen + qoHdrSize

        val hr = ByteArrayInputStream(qoHdrBody)
        val (headerType, _) = readRar5Vint(hr)
        val (headerFlags, _) = readRar5Vint(hr)
        if (headerType != 3L || (headerFlags and 0x0002L) == 0L) return emptyMap()

        if ((headerFlags and 0x0001L) != 0L) readRar5Vint(hr) // extraSize
        val (dataSize, _) = readRar5Vint(hr)
        if (dataSize !in 1L..16L * 1024L * 1024L) return emptyMap()
        if (qoHeaderPos + qoFullHdrLen + dataSize > seeker.size) return emptyMap()

        val (fileFlags, _) = readRar5Vint(hr)
        readRar5Vint(hr) // unpackedSize
        readRar5Vint(hr) // fileAttr
        if ((fileFlags and 0x0002L) != 0L) readExact(hr, 4) // mtime
        if ((fileFlags and 0x0004L) != 0L) readExact(hr, 4) // dataCrc32
        val (compInfoRaw, _) = readRar5Vint(hr)
        if (Rar5CompressionInfo.parse(compInfoRaw).method != 0) return emptyMap()
        readRar5Vint(hr) // hostOs
        val (nameLen, _) = readRar5Vint(hr)
        if (nameLen != 2L) return emptyMap()
        val name = readExact(hr, 2).toString(Charsets.UTF_8)
        if (name != "QO") return emptyMap()

        val qoData = readExact(seeker, dataSize.toInt())
        val cache = HashMap<Long, CachedRar5Header>()
        cache[qoHeaderPos] = CachedRar5Header(qoFullHdrLen, qoHdrBody)

        var qPos = 0
        val crc = CRC32()
        while (qPos < qoData.size) {
            if (qPos + 5 > qoData.size) return emptyMap()
            val expectedCrc = readIntLE(qoData, qPos).toLong() and 0xFFFFFFFFL
            val crcStart = qPos + 4
            val (structSize, structSizeLen) = readRar5VintFromArray(qoData, crcStart) ?: return emptyMap()
            val bodyStart = crcStart + structSizeLen
            val structEndLong = bodyStart.toLong() + structSize
            if (structSize <= 0L || structEndLong > qoData.size.toLong()) return emptyMap()
            val structEnd = structEndLong.toInt()

            crc.reset()
            crc.update(qoData, crcStart, structEnd - crcStart)
            if (crc.value != expectedCrc) return emptyMap()

            var p = bodyStart
            val (_, flagsLen) = readRar5VintFromArray(qoData, p, structEnd) ?: return emptyMap()
            p += flagsLen
            val (relOffset, offLen) = readRar5VintFromArray(qoData, p, structEnd) ?: return emptyMap()
            p += offLen
            val (itemDataSize, dsLen) = readRar5VintFromArray(qoData, p, structEnd) ?: return emptyMap()
            p += dsLen

            if (itemDataSize < 0L || p.toLong() + itemDataSize != structEnd.toLong()) return emptyMap()
            val blockArchivePos = qoHeaderPos - relOffset
            if (blockArchivePos !in 8L..<qoHeaderPos) return emptyMap()

            var hOff = 0
            val itemLen = itemDataSize.toInt()
            while (hOff < itemLen) {
                if (hOff + 5 > itemLen) return emptyMap()
                val hStart = p + hOff
                val (hSize, hVintLen) = readRar5VintFromArray(qoData, hStart + 4, structEnd)
                    ?: return emptyMap()
                val fullLen = 4L + hVintLen + hSize
                if (hSize <= 0L || hSize > 16L * 1024L * 1024L || hOff.toLong() + fullLen > itemLen.toLong()) {
                    return emptyMap()
                }
                val hdrBody = qoData.copyOfRange(hStart + 4 + hVintLen, hStart + fullLen.toInt())
                cache[blockArchivePos + hOff] = CachedRar5Header(fullLen, hdrBody)
                hOff += fullLen.toInt()
            }

            qPos = structEnd
        }

        cache
    } catch (_: Exception) {
        emptyMap()
    } finally {
        seeker.readAheadBytes = prevReadAhead
    }
}

fun indexRemoteRar(seeker: OkHttpRangeSeeker): RarIndex {
    seeker.seek(0L)
    val sig = readExact(seeker, 8)

    val rar5Sig = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
    val rar4Sig = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)

    var isSolid = false
    val entries = mutableListOf<RarEntry>()
    var currentSolidStart = 0L
    var currentSolidGroup = 0
    var groupCounter = 0
    var mainSolidFlag = false

    if (sig.contentEquals(rar5Sig)) {
        var pos = 8L
        var qoCache: Map<Long, CachedRar5Header> = emptyMap()
        var qoAttempted = false

        while (pos < seeker.size) {
            val cached = qoCache[pos]
            val headerBody: ByteArray
            val fullHeaderLen: Long
            if (cached != null) {
                headerBody = cached.headerBody
                fullHeaderLen = cached.fullHeaderLen
            } else {
                seeker.seek(pos)
                readExact(seeker, 4) // Header CRC32
                val (headerSize, vintLen) = readRar5Vint(seeker)
                require(headerSize in 1L..16L * 1024L * 1024L) { "Invalid RAR5 header size: $headerSize" }
                headerBody = readExact(seeker, headerSize.toInt())
                fullHeaderLen = 4L + vintLen + headerSize
            }

            val hr = ByteArrayInputStream(headerBody)
            val (headerType, _) = readRar5Vint(hr)
            val (headerFlags, _) = readRar5Vint(hr)

            val extraSize = if ((headerFlags and 0x0001L) != 0L) readRar5Vint(hr).first else 0L
            val dataSize = if ((headerFlags and 0x0002L) != 0L) readRar5Vint(hr).first else 0L

            val totalBlockLen = fullHeaderLen + dataSize

            when (headerType) {
                1L -> {
                    val (archFlags, _) = readRar5Vint(hr)
                    if ((archFlags and 0x0004L) != 0L) isSolid = true
                    if (!qoAttempted && (headerFlags and 0x0001L) != 0L && extraSize > 0L) {
                        qoAttempted = true
                        val qoPos = parseRar5QuickOpenOffset(headerBody, extraSize, pos)
                        if (qoPos != null && qoPos > pos && qoPos < seeker.size) {
                            qoCache = tryLoadRar5QuickOpen(seeker, qoPos)
                        }
                    }
                }
                4L -> {
                    throw IllegalStateException("RAR5 archive headers are encrypted (-hp); cannot index remote file table")
                }
                2L -> {
                    require((headerFlags and 0x0018L) == 0L) {
                        "Multi-volume split RAR5 entries are not supported"
                    }
                    val (fileFlags, _) = readRar5Vint(hr)
                    val (unpackedSize, _) = readRar5Vint(hr)
                    readRar5Vint(hr) // File attributes

                    if ((fileFlags and 0x0002L) != 0L) readExact(hr, 4) // mtime
                    val dataCrc32: Int? = if ((fileFlags and 0x0004L) != 0L) {
                        readIntLE(readExact(hr, 4), 0)
                    } else {
                        null
                    }

                    val (compInfoRaw, _) = readRar5Vint(hr)
                    val compInfo = Rar5CompressionInfo.parse(compInfoRaw)
                    readRar5Vint(hr) // Host OS
                    val (nameLen, _) = readRar5Vint(hr)
                    val filename = readExact(hr, nameLen.toInt()).toString(Charsets.UTF_8)

                    var encryptionSpec: RarEncryptionSpec.Rar5Aes256? = null
                    var isRedir = false
                    if (extraSize > 0L && hr.available() > 0) {
                        while (hr.available() > 0) {
                            val (recSize, _) = readRar5Vint(hr)
                            if (recSize <= 0L || recSize > hr.available()) break
                            val (recType, typeLen) = readRar5Vint(hr)
                            val recPayloadLen = (recSize - typeLen).toInt()
                            val recData = if (recPayloadLen > 0) readExact(hr, recPayloadLen) else ByteArray(0)

                            if (recType == 0x01L && recData.isNotEmpty()) {
                                val er = ByteArrayInputStream(recData)
                                readRar5Vint(er) // crypt version (0 = AES-256)
                                val (cryptFlags, _) = readRar5Vint(er)
                                val kdfCount = er.read()
                                val salt = readExact(er, 16)
                                val iv = readExact(er, 16)
                                val hasPswCheck = (cryptFlags and 0x01L) != 0L
                                val useHmac = (cryptFlags and 0x02L) != 0L
                                val pswCheck = if (hasPswCheck) readExact(er, 8) else null
                                val pswCheckCsum = if (hasPswCheck) readExact(er, 4) else null
                                encryptionSpec = RarEncryptionSpec.Rar5Aes256(
                                    kdfCount = kdfCount,
                                    salt = salt,
                                    iv = iv,
                                    useHmac = useHmac,
                                    pswCheck = pswCheck,
                                    pswCheckCsum = pswCheckCsum,
                                )
                            } else if (recType == 0x05L) {
                                isRedir = true
                            }
                        }
                    }

                    val isDir = (fileFlags and 0x0001L) != 0L
                    if (compInfo.isSolid) isSolid = true

                    var fetchStart = pos
                    var entryGroup = 0
                    if (!isDir && !isRedir) {
                        if (compInfo.method == 0) {
                            entryGroup = ++groupCounter
                        } else if (!compInfo.isSolid || currentSolidStart == 0L) {
                            currentSolidStart = pos
                            currentSolidGroup = ++groupCounter
                            entryGroup = currentSolidGroup
                        } else {
                            fetchStart = currentSolidStart
                            entryGroup = currentSolidGroup
                        }
                    }

                    entries.add(
                        RarEntry(
                            format = RarFormat.RAR5,
                            filename = filename,
                            headerPos = pos,
                            payloadPos = pos + fullHeaderLen,
                            packedSize = dataSize,
                            fetchStartPos = fetchStart,
                            totalSize = totalBlockLen,
                            unpackSize = unpackedSize,
                            unpackVersion = when (compInfo.version) {
                                0 -> 50
                                1 -> if (compInfo.extraDist) 70 else 50
                                else -> 0
                            },
                            method = compInfo.method,
                            dictSize = compInfo.dictSize,
                            dataCrc32 = dataCrc32,
                            isDir = isDir,
                            isSolid = compInfo.isSolid,
                            solidGroup = entryGroup,
                            encryption = encryptionSpec,
                            isRedir = isRedir,
                        ),
                    )
                }
                5L -> break
            }

            pos += totalBlockLen
        }
        return RarIndex(format = RarFormat.RAR5, isSolid = isSolid, entries = entries)
    }

    if (sig.copyOfRange(0, 7).contentEquals(rar4Sig)) {
        var maxUnpackVer = 0
        var pos = 7L
        while (pos < seeker.size) {
            seeker.seek(pos)
            val baseHdr = readExact(seeker, 7)
            val headType = baseHdr[2].toInt() and 0xFF
            val headFlags = readUShortLE(baseHdr, 3)
            val headSize = readUShortLE(baseHdr, 5).toLong()

            var addSize = 0L
            var consumed = 7
            if ((headFlags and 0x8000) != 0 || headType == 0x74) {
                val addBuf = readExact(seeker, 4)
                addSize = readIntLE(addBuf, 0).toLong() and 0xFFFFFFFFL
                consumed = 11
            }

            when (headType) {
                0x73 -> {
                    if ((headFlags and 0x0080) != 0) {
                        throw IllegalStateException("RAR4 archive headers are encrypted (-hp); cannot index remote file table")
                    }
                    if ((headFlags and 0x0008) != 0) {
                        isSolid = true
                        mainSolidFlag = true
                    }
                }
                0x74 -> {
                    require((headFlags and 0x0003) == 0) {
                        "Multi-volume split RAR4 entries are not supported"
                    }
                    require(headSize >= consumed) { "Corrupt RAR4 file header size: $headSize" }
                    val remHdr = readExact(seeker, (headSize - consumed).toInt())
                    val nameOffset = if ((headFlags and 0x0100) != 0) 29 else 21
                    require(remHdr.size >= nameOffset) {
                        "Corrupt RAR4 file header: truncated fixed fields ($nameOffset > ${remHdr.size})"
                    }

                    var unpSize = readIntLE(remHdr, 0).toLong() and 0xFFFFFFFFL
                    val fileCrc32 = readIntLE(remHdr, 5)
                    val unpackVer = remHdr[13].toInt() and 0xFF
                    val method = remHdr[14].toInt() and 0xFF
                    val nameSize = readUShortLE(remHdr, 15)

                    if (unpackVer > maxUnpackVer) maxUnpackVer = unpackVer
                    val entryFormat = when {
                        unpackVer < 20 -> RarFormat.RAR15
                        unpackVer < 29 -> RarFormat.RAR20
                        else -> RarFormat.RAR4
                    }
                    if ((headFlags and 0x0100) != 0) {
                        val highPack = readIntLE(remHdr, 21).toLong() and 0xFFFFFFFFL
                        val highUnp = readIntLE(remHdr, 25).toLong() and 0xFFFFFFFFL
                        addSize = addSize or (highPack shl 32)
                        unpSize = unpSize or (highUnp shl 32)
                    }

                    val actualNameEnd = minOf(remHdr.size, nameOffset + nameSize)
                    val rawName = remHdr.copyOfRange(nameOffset, actualNameEnd)
                    val filename = decodeRar4Filename(rawName, isUnicode = (headFlags and 0x0200) != 0)

                    var encryptionSpec: RarEncryptionSpec? = null
                    if ((headFlags and 0x0004) != 0) {
                        encryptionSpec = if (unpackVer == 13 || unpackVer == 15 || unpackVer == 20 || unpackVer == 26) {
                            RarEncryptionSpec.LegacyCipher(unpackVer)
                        } else {
                            require((headFlags and 0x0400) != 0 && remHdr.size >= actualNameEnd + 8) {
                                "Corrupt RAR4 file header: encrypted entry without salt"
                            }
                            RarEncryptionSpec.Rar4Aes128(remHdr.copyOfRange(actualNameEnd, actualNameEnd + 8))
                        }
                    }

                    val dictBits = (headFlags ushr 5) and 0x07
                    val fileAttr = readIntLE(remHdr, 17)
                    val isDir = dictBits == 7 || (unpackVer < 20 && (fileAttr and 0x10) != 0)
                    val dictSize = if (isDir) 65536 else (65536 shl dictBits)
                    val isSolidEntry = if (unpackVer < 20) mainSolidFlag else (headFlags and 0x0010) != 0
                    if (isSolidEntry) isSolid = true

                    var fetchStart = pos
                    var entryGroup = 0
                    if (!isDir) {
                        if (method == 0x30) {
                            entryGroup = ++groupCounter
                        } else if (!isSolidEntry || currentSolidStart == 0L) {
                            currentSolidStart = pos
                            currentSolidGroup = ++groupCounter
                            entryGroup = currentSolidGroup
                        } else {
                            fetchStart = currentSolidStart
                            entryGroup = currentSolidGroup
                        }
                    }

                    entries.add(
                        RarEntry(
                            format = entryFormat,
                            filename = filename,
                            headerPos = pos,
                            payloadPos = pos + headSize,
                            packedSize = addSize,
                            fetchStartPos = fetchStart,
                            totalSize = headSize + addSize,
                            unpackSize = unpSize,
                            unpackVersion = unpackVer,
                            method = method,
                            dictSize = dictSize,
                            dataCrc32 = fileCrc32,
                            isDir = isDir,
                            isSolid = isSolidEntry,
                            solidGroup = entryGroup,
                            encryption = encryptionSpec,
                        ),
                    )
                }
                0x7a -> {
                    if ((headFlags and 0x0100) != 0 && headSize >= consumed + 25) {
                        val remHdr = readExact(seeker, (headSize - consumed).toInt())
                        val highPack = readIntLE(remHdr, 21).toLong() and 0xFFFFFFFFL
                        addSize = addSize or (highPack shl 32)
                    }
                }
                0x7b -> break
            }

            pos += headSize + addSize
        }
        val archiveFormat = when {
            maxUnpackVer == 0 -> RarFormat.RAR4
            maxUnpackVer < 20 -> RarFormat.RAR15
            maxUnpackVer < 29 -> RarFormat.RAR20
            else -> RarFormat.RAR4
        }
        return RarIndex(format = archiveFormat, isSolid = isSolid, entries = entries)
    }

    throw IllegalArgumentException("Not a valid RAR4 or RAR5 archive")
}

private val NULL_OUTPUT_STREAM = object : OutputStream() {
    override fun write(b: Int) = Unit
    override fun write(b: ByteArray, off: Int, len: Int) = Unit
}

private class BoundedInputStream(
    private val input: InputStream,
    private var remaining: Long,
) : InputStream() {
    override fun read(): Int {
        if (remaining <= 0L) return -1
        val b = input.read()
        if (b >= 0) remaining--
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (remaining <= 0L) return -1
        val toRead = minOf(len.toLong(), remaining).toInt()
        val n = input.read(b, off, toRead)
        if (n > 0) remaining -= n
        return n
    }

    fun skipRemaining() {
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (input.read() < 0) throw EOFException("Unexpected EOF skipping RAR entry padding")
                remaining--
            }
        }
    }
}

private fun decodeChainEntry(
    source: BufferedSource,
    rawInput: InputStream,
    entry: RarChainEntry,
    decompressor: UnifiedRarDecompressor,
    out: OutputStream,
    password: String? = null,
) {
    val normMethod = if (entry.format == RarFormat.RAR5) entry.method else entry.method - 0x30
    // Fast path: skip unneeded unencrypted stored entries directly without copying/hashing.
    if (out === NULL_OUTPUT_STREAM && normMethod == 0 && !entry.isEncrypted) {
        if (entry.packedSize > 0L) {
            source.skip(entry.packedSize)
        }
        return
    }

    val boundedInput = BoundedInputStream(rawInput, entry.packedSize)
    decompressor.decodeEntry(
        entry = entry,
        packedInput = boundedInput,
        out = out,
        password = password,
    )
    boundedInput.skipRemaining()
}

fun extractEntry(
    source: BufferedSource,
    streamStartPos: Long,
    req: RarImageRequest,
    password: String? = null,
): Buffer {
    val resultBuffer = Buffer()
    if (req.chain.isEmpty()) return resultBuffer

    val decompressor = UnifiedRarDecompressor()
    val resultOut = resultBuffer.outputStream()
    val rawInput = source.inputStream()
    var currentPos = streamStartPos

    req.chain.forEachIndexed { idx, entry ->
        val gap = entry.payloadPos - currentPos
        if (gap > 0L) {
            source.skip(gap)
            currentPos += gap
        }

        val isTarget = idx == req.chain.lastIndex
        decodeChainEntry(
            source = source,
            rawInput = rawInput,
            entry = entry,
            decompressor = decompressor,
            out = if (isTarget) resultOut else NULL_OUTPUT_STREAM,
            password = password,
        )
        currentPos += entry.packedSize
    }

    return resultBuffer
}

class RarSolidSessionPool(
    private val maxActiveSessions: Int = 2,
    private val idleTimeoutMs: Long = 30_000L,
) {
    private data class SessionKey(val url: String, val firstHeaderPos: Long)

    private val poolLock = ReentrantLock()
    private val sessions = LinkedHashMap<SessionKey, SolidSession>(4, 0.75f, true)
    private val reaper = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "rar-solid-reaper").apply { isDaemon = true }
    }

    fun extract(
        req: RarImageRequest,
        openStream: (startPos: Long) -> Response,
    ): Buffer {
        val first = req.chain.firstOrNull()
            ?: throw IOException("Empty RAR chain for ${req.name}")
        val key = SessionKey(req.url, first.headerPos)

        val evicted = mutableListOf<SolidSession>()
        val session = poolLock.withLock {
            val existing = sessions[key]
            if (existing != null) {
                existing
            } else {
                val created = SolidSession(idleTimeoutMs, reaper)
                sessions[key] = created
                while (sessions.size > maxActiveSessions) {
                    val oldestKey = sessions.keys.first()
                    if (oldestKey == key) break
                    sessions.remove(oldestKey)?.let { evicted.add(it) }
                }
                created
            }
        }
        evicted.forEach { it.closeAsync() }

        return session.extract(req, openStream)
    }

    private class SolidSession(
        private val idleTimeoutMs: Long,
        private val reaper: java.util.concurrent.ScheduledExecutorService,
    ) {
        private val lock = ReentrantLock()
        private val orderChanged = lock.newCondition()
        private val waitingTargets = java.util.TreeMap<Long, Int>()
        private var response: Response? = null
        private var source: BufferedSource? = null
        private var rawInput: InputStream? = null
        private var decompressor: UnifiedRarDecompressor? = null
        private var currentPos = 0L
        private var lastCompletedHeaderPos = -1L
        private var generation = 0L
        private var idleTask: ScheduledFuture<*>? = null

        private val skippedCache = LinkedHashMap<Long, ByteArray>(16, 0.75f, true)
        private var skippedCacheBytes = 0L

        fun extract(
            req: RarImageRequest,
            openStream: (startPos: Long) -> Response,
        ): Buffer = lock.withLock {
            cancelIdleTimerLocked()
            val target = req.chain.last()
            waitingTargets[target.headerPos] = (waitingTargets[target.headerPos] ?: 0) + 1
            try {
                skippedCache.remove(target.headerPos)?.let { cached ->
                    skippedCacheBytes -= cached.size
                    return Buffer().write(cached)
                }

                // Let concurrent requests for earlier entries in the same solid group advance first
                val waitDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(250L)
                while ((waitingTargets.firstEntry()?.key ?: target.headerPos) < target.headerPos) {
                    val remainingNanos = waitDeadline - System.nanoTime()
                    if (remainingNanos <= 0L) break
                    orderChanged.awaitNanos(remainingNanos)
                    skippedCache.remove(target.headerPos)?.let { cached ->
                        skippedCacheBytes -= cached.size
                        return Buffer().write(cached)
                    }
                }

                val lastIdx = req.chain.indexOfFirst { it.headerPos == lastCompletedHeaderPos }
                val canContinue = response != null &&
                    source != null &&
                    rawInput != null &&
                    decompressor != null &&
                    lastIdx >= 0 &&
                    lastIdx < req.chain.lastIndex

                if (canContinue) {
                    try {
                        return advanceLocked(req, startIndex = lastIdx + 1)
                    } catch (_: IOException) {
                        closeStreamLocked()
                    }
                }

                closeStreamLocked()
                val rangeStart = req.chain.first().payloadPos
                val resp = openStream(rangeStart)
                if (!resp.isSuccessful) {
                    val code = resp.code
                    resp.close()
                    throw IOException("HTTP $code while streaming solid RAR from $rangeStart")
                }
                if (resp.code == 200 && rangeStart > 0L) {
                    resp.close()
                    throw IOException("Server ignored Range header (HTTP 200 instead of 206)")
                }

                val bodySource = resp.body.source()
                response = resp
                source = bodySource
                rawInput = bodySource.inputStream()
                decompressor = UnifiedRarDecompressor()
                currentPos = if (resp.code == 206) rangeStart else 0L
                lastCompletedHeaderPos = -1L

                try {
                    return advanceLocked(req, startIndex = 0)
                } catch (e: Exception) {
                    closeStreamLocked()
                    throw e
                }
            } finally {
                val count = waitingTargets[target.headerPos] ?: 0
                if (count <= 1) {
                    waitingTargets.remove(target.headerPos)
                } else {
                    waitingTargets[target.headerPos] = count - 1
                }
                orderChanged.signalAll()
                scheduleIdleCloseLocked()
            }
        }

        private fun advanceLocked(req: RarImageRequest, startIndex: Int): Buffer {
            val src = source ?: throw IOException("Solid stream closed")
            val raw = rawInput ?: throw IOException("Solid stream closed")
            val dec = decompressor ?: throw IOException("Solid decompressor uninitialized")
            val resultBuffer = Buffer()
            val resultOut = resultBuffer.outputStream()

            for (idx in startIndex..req.chain.lastIndex) {
                val entry = req.chain[idx]
                val gap = entry.payloadPos - currentPos
                if (gap < 0L) {
                    throw IOException("Solid stream desynced: currentPos=$currentPos > payloadPos=${entry.payloadPos}")
                }
                if (gap > 0L) {
                    src.skip(gap)
                    currentPos += gap
                }

                val isTarget = idx == req.chain.lastIndex
                if (isTarget) {
                    decodeChainEntry(
                        source = src,
                        rawInput = raw,
                        entry = entry,
                        decompressor = dec,
                        out = resultOut,
                    )
                } else if (entry.unpackSize in 1L..MAX_CACHE_ENTRY_BYTES && !skippedCache.containsKey(entry.headerPos)) {
                    val baos = ByteArrayOutputStream(entry.unpackSize.toInt())
                    decodeChainEntry(
                        source = src,
                        rawInput = raw,
                        entry = entry,
                        decompressor = dec,
                        out = baos,
                    )
                    putSkippedCacheLocked(entry.headerPos, baos.toByteArray())
                } else {
                    decodeChainEntry(
                        source = src,
                        rawInput = raw,
                        entry = entry,
                        decompressor = dec,
                        out = NULL_OUTPUT_STREAM,
                    )
                }

                currentPos += entry.packedSize
                lastCompletedHeaderPos = entry.headerPos
            }

            return resultBuffer
        }

        private fun putSkippedCacheLocked(headerPos: Long, bytes: ByteArray) {
            if (bytes.size > MAX_CACHE_ENTRY_BYTES) return
            skippedCache.remove(headerPos)?.let { skippedCacheBytes -= it.size }
            while (skippedCacheBytes + bytes.size > MAX_SKIPPED_CACHE_BYTES && skippedCache.isNotEmpty()) {
                val oldestKey = skippedCache.keys.first()
                skippedCache.remove(oldestKey)?.let { skippedCacheBytes -= it.size }
            }
            skippedCache[headerPos] = bytes
            skippedCacheBytes += bytes.size
        }

        private fun cancelIdleTimerLocked() {
            generation++
            idleTask?.cancel(false)
            idleTask = null
        }

        private fun scheduleIdleCloseLocked() {
            val token = ++generation
            idleTask = reaper.schedule(
                {
                    lock.withLock {
                        if (generation == token) {
                            closeStreamLocked()
                            skippedCache.clear()
                            skippedCacheBytes = 0L
                        }
                    }
                },
                idleTimeoutMs,
                TimeUnit.MILLISECONDS,
            )
        }

        private fun closeStreamLocked() {
            try {
                response?.close()
            } catch (_: Exception) {
            }
            response = null
            source = null
            rawInput = null
            decompressor = null
            currentPos = 0L
            lastCompletedHeaderPos = -1L
        }

        fun closeAsync() {
            reaper.execute {
                lock.withLock {
                    cancelIdleTimerLocked()
                    closeStreamLocked()
                    skippedCache.clear()
                    skippedCacheBytes = 0L
                }
            }
        }

        companion object {
            private const val MAX_CACHE_ENTRY_BYTES = 8L * 1024L * 1024L
            private const val MAX_SKIPPED_CACHE_BYTES = 24L * 1024L * 1024L
        }
    }
}
