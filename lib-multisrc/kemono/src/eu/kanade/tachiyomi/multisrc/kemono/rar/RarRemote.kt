package eu.kanade.tachiyomi.multisrc.kemono.rar

import android.os.SystemClock
import eu.kanade.tachiyomi.multisrc.kemono.RarChainEntry
import eu.kanade.tachiyomi.multisrc.kemono.RarImageRequest
import keiyoushi.zip.range
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import okio.BufferedSource
import okio.buffer
import okio.source
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID.randomUUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.CRC32
import kotlin.concurrent.withLock

private val NO_STORE_CACHE_CONTROL = CacheControl.Builder().noStore().build()
private const val MAX_IMAGE_BYTES = 100L * 1024L * 1024L
private const val SOLID_LOOKBEHIND_CACHE_WINDOW = 6

class CancelSignal(
    private val isExternalCancelled: () -> Boolean = { false },
) {
    @Volatile
    private var cancelled = false

    @Volatile
    private var activeCall: Call? = null

    val isCancelled: Boolean
        get() = cancelled || isExternalCancelled()

    fun attach(call: Call) {
        activeCall = call
        if (isCancelled) call.cancel()
    }

    fun detach(call: Call) {
        if (activeCall === call) activeCall = null
    }

    fun cancel() {
        cancelled = true
        activeCall?.cancel()
    }

    fun checkCanceled() {
        if (isCancelled) throw IOException("Canceled")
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
        cancelSignal: CancelSignal? = null,
    ): Long {
        cancelSignal?.checkCanceled()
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
                cancelSignal?.checkCanceled()
                crc.update(b)
                out.write(b)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                if (len > 0) {
                    cancelSignal?.checkCanceled()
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

                RarFormat.RAR15, RarFormat.RAR20 -> {
                    throw UnsupportedOperationException("RAR1.5/RAR2.0 not supported")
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
    private val cancelSignal: CancelSignal? = null,
    initialBuf: ByteArray = ByteArray(0),
    initialETag: String? = null,
    initialLastModified: String? = null,
) : InputStream() {

    @Volatile
    var eTag: String? = initialETag
        private set

    @Volatile
    var lastModified: String? = initialLastModified
        private set

    var pos: Long = 0L
        private set

    private class CachedWindow(val start: Long, val data: ByteArray)

    private val pageCache = object : LinkedHashMap<Long, CachedWindow>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, CachedWindow>): Boolean = size > 8
    }

    init {
        if (initialBuf.isNotEmpty()) {
            pageCache[0L] = CachedWindow(0L, initialBuf)
        }
    }

    companion object {
        private const val INITIAL_PROBE_BYTES = 4 * 1024
        private const val SMALL_ARCHIVE_THRESHOLD = 256 * 1024L

        private class ProbeResult(
            val resolvedUrl: String,
            val size: Long,
            val initialBytes: ByteArray,
            val eTag: String?,
            val lastModified: String?,
        )

        fun create(
            url: String,
            client: OkHttpClient,
            headers: Headers = Headers.headersOf(),
            readAheadBytes: Int = 2 * 1024,
            cancelSignal: CancelSignal? = null,
        ): OkHttpRangeSeeker {
            cancelSignal?.checkCanceled()

            fun executeProbe(range: LongRange): ProbeResult {
                val rangeReq = Request.Builder()
                    .url(url)
                    .headers(headers)
                    .range(range)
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

                        val eTag = resp.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                        val lastModified = resp.header("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }

                        return when (resp.code) {
                            206 -> {
                                val contentRange = resp.header("Content-Range").orEmpty()
                                val size = contentRange.substringAfterLast('/', "").toLongOrNull() ?: -1L
                                require(size > 0L) { "Could not determine remote RAR size from $resolvedUrl" }
                                ProbeResult(resolvedUrl, size, resp.body.bytes(), eTag, lastModified)
                            }
                            200 -> {
                                val cl = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                                if (cl in 1L..SMALL_ARCHIVE_THRESHOLD) {
                                    val bytes = resp.body.bytes()
                                    ProbeResult(resolvedUrl, bytes.size.toLong(), bytes, eTag, lastModified)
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
            val probe = try {
                executeProbe(0L..<INITIAL_PROBE_BYTES)
            } catch (_: RangeNotSatisfiableException) {
                executeProbe(0L..0L)
            }

            val effectiveReadAhead = if (probe.size in 1L..SMALL_ARCHIVE_THRESHOLD) {
                probe.size.toInt()
            } else {
                readAheadBytes
            }

            return OkHttpRangeSeeker(
                url = probe.resolvedUrl,
                client = client,
                headers = headers,
                size = probe.size,
                readAheadBytes = effectiveReadAhead,
                cancelSignal = cancelSignal,
                initialBuf = probe.initialBytes,
                initialETag = probe.eTag,
                initialLastModified = probe.lastModified,
            )
        }

        private class RangeNotSatisfiableException : IOException()
    }

    fun fetchRange(start: Long, end: Long): ByteArray {
        cancelSignal?.checkCanceled()
        val s = maxOf(0L, start)
        val e = minOf(size - 1L, end)
        if (s > e) throw EOFException("Requested range out of bounds: $s..$e (size=$size)")
        val expectedLen = e - s + 1L
        require(expectedLen <= Int.MAX_VALUE.toLong()) { "Range exceeds 2 GB ($expectedLen bytes)" }

        val hit = pageCache.values.firstOrNull { s >= it.start && e < it.start + it.data.size }
        if (hit != null) {
            pageCache[hit.start]
            val innerStart = (s - hit.start).toInt()
            return hit.data.copyOfRange(innerStart, innerStart + expectedLen.toInt())
        }

        val req = Request.Builder()
            .url(url)
            .headers(headers)
            .range(s..e)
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
                    throw IOException("Server returned HTML instead of binary range")
                }
                if (resp.code == 200 && (s > 0L || expectedLen < size)) {
                    throw IOException("Server ignored Range header (HTTP 200 instead of 206)")
                }
                if (resp.code != 206 && resp.code != 200) {
                    throw IOException("Unexpected HTTP ${resp.code}")
                }
                if (eTag == null) {
                    eTag = resp.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                }
                if (lastModified == null) {
                    lastModified = resp.header("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }
                }
                return resp.body.bytes()
            }
        } finally {
            cancelSignal?.detach(call)
        }
    }

    fun readAt(offset: Long, dest: ByteArray, destOff: Int, len: Int, maxEnd: Long = size - 1L): Int {
        if (len == 0) return 0
        cancelSignal?.checkCanceled()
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

    fun seek(offset: Long) {
        require(offset >= 0L) { "Negative seek position: $offset" }
        pos = offset
    }

    override fun read(): Int {
        val single = ByteArray(1)
        val n = read(single, 0, 1)
        return if (n <= 0) -1 else single[0].toInt() and 0xFF
    }

    override fun close() = Unit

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
    private val cancelSignal: CancelSignal? = null,
) : InputStream() {
    override fun read(): Int {
        if (remaining <= 0L) return -1
        cancelSignal?.checkCanceled()
        val b = input.read()
        if (b >= 0) remaining--
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (remaining <= 0L) return -1
        cancelSignal?.checkCanceled()
        val toRead = minOf(len.toLong(), remaining).toInt()
        val n = input.read(b, off, toRead)
        if (n > 0) remaining -= n
        return n
    }

    fun skipRemaining() {
        while (remaining > 0L) {
            cancelSignal?.checkCanceled()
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
    cancelSignal: CancelSignal? = null,
) {
    cancelSignal?.checkCanceled()
    if (out !== NULL_OUTPUT_STREAM) {
        require(entry.unpackSize in 0L..MAX_IMAGE_BYTES) {
            "RAR entry at headerPos=${entry.headerPos} size (${entry.unpackSize} bytes) exceeds limit ($MAX_IMAGE_BYTES bytes)"
        }
    }

    val normMethod = if (entry.format == RarFormat.RAR5) entry.method else entry.method - 0x30
    // Fast path: skip unneeded unencrypted stored entries directly without copying/hashing.
    if (out === NULL_OUTPUT_STREAM && normMethod == 0 && !entry.isEncrypted) {
        if (entry.packedSize > 0L) {
            source.skip(entry.packedSize)
        }
        return
    }

    val boundedInput = BoundedInputStream(rawInput, entry.packedSize, cancelSignal)
    decompressor.decodeEntry(
        entry = entry,
        packedInput = boundedInput,
        out = out,
        password = password,
        cancelSignal = cancelSignal,
    )
    boundedInput.skipRemaining()
}

fun extractEntry(
    source: BufferedSource,
    streamStartPos: Long,
    req: RarImageRequest,
    password: String? = null,
    cancelSignal: CancelSignal? = null,
): Buffer {
    val resultBuffer = Buffer()
    if (req.chain.isEmpty()) return resultBuffer

    val decompressor = UnifiedRarDecompressor()
    val resultOut = resultBuffer.outputStream()
    val rawInput = source.inputStream()
    var currentPos = streamStartPos

    req.chain.forEachIndexed { idx, entry ->
        cancelSignal?.checkCanceled()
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
            cancelSignal = cancelSignal,
        )
        currentPos += entry.packedSize
    }

    return resultBuffer
}

class RarSolidSessionPool(
    private val maxActiveSessions: Int = 2,
    private val idleTimeoutMs: Long = 45_000L,
    private val maxCachedEntryBytes: Long = 16L * 1024L * 1024L,
    private val maxSessionCacheBytes: Long = 64L * 1024L * 1024L,
    cacheDir: File? = null,
    private val maxDiskCacheBytes: Long = DEFAULT_MAX_DISK_CACHE_BYTES,
    private val maxArchiveDiskCacheBytes: Long = DEFAULT_MAX_DISK_CACHE_BYTES,
) {
    private data class SessionKey(val url: String, val firstHeaderPos: Long)

    private val sessions = LinkedHashMap<SessionKey, SolidSession>(maxActiveSessions + 1, 0.75f, true)
    private val diskCache: RarDiskPrefixCache? =
        cacheDir?.let { RarDiskPrefixCache.forDirectory(it, maxDiskCacheBytes, maxArchiveDiskCacheBytes) }

    fun setMaxDiskCacheBytes(maxBytes: Long) {
        diskCache?.setMaxTotalBytes(maxBytes)
    }

    fun setMaxArchiveDiskCacheBytes(maxBytes: Long) {
        diskCache?.setMaxPerArchiveBytes(maxBytes)
    }

    data class CachedSolidEntry(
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

    fun extract(
        req: RarImageRequest,
        shouldCacheEntry: (RarChainEntry) -> Boolean = { true },
        cancelSignal: CancelSignal = CancelSignal(),
        archiveName: String? = null,
        openStream: (startPos: Long, attemptCancelSignal: CancelSignal) -> Response,
    ): Buffer {
        val first = req.chain.firstOrNull()
            ?: throw IOException("Empty RAR chain for ${req.name}")
        val key = SessionKey(req.url, first.headerPos)
        val initialGroupEnd = maxOf(
            req.solidEndPosInclusive,
            req.chain.last().let { it.payloadPos + it.packedSize - 1L },
        )

        val evicted = mutableListOf<SolidSession>()
        val session = synchronized(sessions) {
            val now = SystemClock.elapsedRealtime()
            val it = sessions.entries.iterator()
            while (it.hasNext()) {
                val (k, s) = it.next()
                if (k != key && now - s.lastUsedMs > idleTimeoutMs) {
                    evicted.add(s)
                    it.remove()
                }
            }
            sessions.getOrPut(key) {
                SolidSession(
                    url = req.url,
                    firstHeaderPos = first.headerPos,
                    initialChain = req.chain,
                    initialSolidEndPos = initialGroupEnd,
                    maxCachedEntryBytes = maxCachedEntryBytes,
                    maxSessionCacheBytes = maxSessionCacheBytes,
                    diskCache = diskCache,
                )
            }.also {
                while (sessions.size > maxActiveSessions) {
                    val eldestKey = sessions.keys.firstOrNull { k -> k != key } ?: break
                    sessions.remove(eldestKey)?.let(evicted::add)
                }
            }
        }
        evicted.forEach { it.close() }

        return session.extract(
            req = req,
            shouldCacheEntry = shouldCacheEntry,
            cancelSignal = cancelSignal,
            archiveName = archiveName,
            openStream = openStream,
        )
    }

    private class SolidSession(
        private val url: String,
        private val firstHeaderPos: Long,
        initialChain: List<RarChainEntry>,
        initialSolidEndPos: Long,
        private val maxCachedEntryBytes: Long,
        private val maxSessionCacheBytes: Long,
        private val diskCache: RarDiskPrefixCache?,
    ) {
        private class Waiter(
            val targetHeaderPos: Long,
            val cancelSignal: CancelSignal,
            val shouldCacheEntry: (RarChainEntry) -> Boolean,
            val archiveName: String?,
            val openStream: (startPos: Long, attemptCancelSignal: CancelSignal) -> Response,
        ) {
            var completed: Boolean = false
            var result: ByteArray? = null
            var error: Throwable? = null
        }

        private val stateLock = ReentrantLock()
        private val stateChanged = stateLock.newCondition()

        private var chainEntries: List<RarChainEntry> = initialChain
        private var solidEndPosInclusive: Long = initialSolidEndPos
        private var response: Response? = null
        private var source: BufferedSource? = null
        private var rawInput: InputStream? = null
        private var decompressor: UnifiedRarDecompressor? = null
        private var currentPos = 0L
        private var nextListIdx = 0
        private var cachedBytesTotal = 0L
        private val spilloverCache = LinkedHashMap<Long, ByteArray>(16, 0.75f, true)

        private val pendingWaiters = ArrayList<Waiter>()
        private var pumpRunning = false
        private var sessionClosed = false

        @Volatile
        private var currentAttemptCancelSignal: CancelSignal? = null

        @Volatile
        var lastUsedMs: Long = SystemClock.elapsedRealtime()
            private set

        fun extract(
            req: RarImageRequest,
            shouldCacheEntry: (RarChainEntry) -> Boolean,
            cancelSignal: CancelSignal,
            archiveName: String? = null,
            openStream: (startPos: Long, attemptCancelSignal: CancelSignal) -> Response,
        ): Buffer {
            lastUsedMs = SystemClock.elapsedRealtime()
            cancelSignal.checkCanceled()

            val target = req.chain.lastOrNull()
                ?: throw IOException("Empty RAR chain for ${req.name}")
            val reqEndPos = maxOf(
                req.solidEndPosInclusive,
                target.payloadPos + target.packedSize - 1L,
            )

            val waiter: Waiter
            var becomePump: Boolean

            stateLock.withLock {
                if (sessionClosed) {
                    throw IOException("Solid RAR session closed")
                }
                spilloverCache[target.headerPos]?.let { return Buffer().write(it) }

                if (req.chain.size > chainEntries.size) {
                    chainEntries = req.chain
                } else if (chainEntries.none { it.headerPos == target.headerPos } && nextListIdx == 0) {
                    chainEntries = req.chain
                }
                if (reqEndPos > solidEndPosInclusive) {
                    solidEndPosInclusive = reqEndPos
                }

                waiter = Waiter(
                    targetHeaderPos = target.headerPos,
                    cancelSignal = cancelSignal,
                    shouldCacheEntry = shouldCacheEntry,
                    archiveName = archiveName,
                    openStream = openStream,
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
                        if (waiter.cancelSignal.isCancelled) {
                            pendingWaiters.remove(waiter)
                            if (pendingWaiters.isEmpty() || pendingWaiters.all { it.cancelSignal.isCancelled }) {
                                currentAttemptCancelSignal?.cancel()
                            }
                            stateChanged.signalAll()
                            throw IOException("Canceled")
                        }
                        if (sessionClosed) {
                            pendingWaiters.remove(waiter)
                            throw IOException("Solid RAR session closed")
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

            waiter.result?.let { return Buffer().write(it) }
            throw waiter.error ?: IOException("Failed to extract solid RAR entry '${req.name}'")
        }

        private fun pruneCanceledWaitersLocked() {
            if (pendingWaiters.isEmpty()) return
            var removedAny = false
            val it = pendingWaiters.iterator()
            while (it.hasNext()) {
                val w = it.next()
                if (w.cancelSignal.isCancelled) {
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

        private fun resolveTargetIndexLocked(headerPos: Long, entries: List<RarChainEntry>): Int {
            val idx = entries.indexOfFirst { it.headerPos == headerPos }
            return if (idx >= 0) idx else entries.lastIndex
        }

        private fun runPump(ownerWaiter: Waiter? = null) {
            var reusedStream: Boolean
            var staleRetries = 0
            try {
                while (true) {
                    val activeParams: Waiter
                    val minTargetIdx: Int
                    val snapshotEntries: List<RarChainEntry>
                    val snapshotEndPos: Long

                    stateLock.withLock {
                        pruneCanceledWaitersLocked()
                        if (sessionClosed || pendingWaiters.isEmpty()) {
                            return
                        }
                        snapshotEntries = chainEntries
                        snapshotEndPos = solidEndPosInclusive
                        activeParams = pendingWaiters.first()
                        minTargetIdx = pendingWaiters.minOf { resolveTargetIndexLocked(it.targetHeaderPos, snapshotEntries) }
                    }

                    if (source == null || rawInput == null || decompressor == null || nextListIdx > minTargetIdx) {
                        closeStream()
                        nextListIdx = 0
                        reusedStream = false
                    } else {
                        reusedStream = true
                    }

                    val attemptCancelSignal = CancelSignal {
                        stateLock.withLock {
                            sessionClosed || (pendingWaiters.isNotEmpty() && pendingWaiters.all { it.cancelSignal.isCancelled })
                        }
                    }
                    currentAttemptCancelSignal = attemptCancelSignal

                    try {
                        if (source == null || rawInput == null || decompressor == null) {
                            openFreshStream(
                                entries = snapshotEntries,
                                groupEndInclusive = snapshotEndPos,
                                openStream = activeParams.openStream,
                                attemptCancelSignal = attemptCancelSignal,
                                archiveName = activeParams.archiveName,
                            )
                        }

                        val src = source ?: throw IOException("Solid stream closed")
                        val raw = rawInput ?: throw IOException("Solid stream closed")
                        val dec = decompressor ?: throw IOException("Solid decompressor uninitialized")

                        while (true) {
                            val curIdx = nextListIdx
                            val currentEntries: List<RarChainEntry>
                            val waitersForCur: List<Waiter>
                            val maxTargetIdx: Int
                            val stepParams: Waiter

                            stateLock.withLock {
                                pruneCanceledWaitersLocked()
                                if (sessionClosed || pendingWaiters.isEmpty()) {
                                    return
                                }
                                currentEntries = chainEntries
                                maxTargetIdx = pendingWaiters.maxOf { resolveTargetIndexLocked(it.targetHeaderPos, currentEntries) }
                                if (curIdx > maxTargetIdx || curIdx >= currentEntries.size) {
                                    waitersForCur = emptyList()
                                    stepParams = pendingWaiters.first()
                                } else {
                                    val entryAtCur = currentEntries[curIdx]
                                    waitersForCur = pendingWaiters.filter { it.targetHeaderPos == entryAtCur.headerPos }
                                    stepParams = waitersForCur.firstOrNull() ?: pendingWaiters.first()
                                }
                            }

                            if (curIdx > maxTargetIdx || curIdx >= currentEntries.size) {
                                break
                            }

                            val entry = currentEntries[curIdx]
                            val gap = entry.payloadPos - currentPos
                            if (gap < 0L) {
                                throw IOException("Solid stream desynced: currentPos=$currentPos > payloadPos=${entry.payloadPos}")
                            }
                            if (gap > 0L) {
                                attemptCancelSignal.checkCanceled()
                                src.skip(gap)
                                currentPos += gap
                            }

                            if (waitersForCur.isNotEmpty()) {
                                require(entry.unpackSize in 0L..MAX_IMAGE_BYTES) {
                                    "RAR entry at headerPos=${entry.headerPos} size (${entry.unpackSize} bytes) exceeds limit ($MAX_IMAGE_BYTES bytes)"
                                }
                                val baos = ByteArrayOutputStream(entry.unpackSize.toInt().coerceAtLeast(32))
                                decodeChainEntry(
                                    source = src,
                                    rawInput = raw,
                                    entry = entry,
                                    decompressor = dec,
                                    out = baos,
                                    cancelSignal = attemptCancelSignal,
                                )
                                val bytes = baos.toByteArray()
                                stateLock.withLock {
                                    val allMatching = pendingWaiters.filter { it.targetHeaderPos == entry.headerPos }
                                    for (i in allMatching.indices) {
                                        val w = allMatching[i]
                                        w.result = if (i == 0) bytes else bytes.copyOf()
                                        w.completed = true
                                    }
                                    pendingWaiters.removeAll(allMatching.toSet())
                                    if (bytes.size in 1..maxCachedEntryBytes.toInt()) {
                                        putSpilloverLocked(entry.headerPos, bytes)
                                    }
                                    stateChanged.signalAll()
                                }
                            } else {
                                val isNearTarget = (maxTargetIdx - curIdx) <= SOLID_LOOKBEHIND_CACHE_WINDOW
                                if (isNearTarget &&
                                    stepParams.shouldCacheEntry(entry) &&
                                    entry.unpackSize in 1L..maxCachedEntryBytes
                                ) {
                                    val baos = ByteArrayOutputStream(entry.unpackSize.toInt())
                                    decodeChainEntry(
                                        source = src,
                                        rawInput = raw,
                                        entry = entry,
                                        decompressor = dec,
                                        out = baos,
                                        cancelSignal = attemptCancelSignal,
                                    )
                                    val bytes = baos.toByteArray()
                                    stateLock.withLock {
                                        val lateWaiters = pendingWaiters.filter { it.targetHeaderPos == entry.headerPos }
                                        if (lateWaiters.isNotEmpty()) {
                                            for (i in lateWaiters.indices) {
                                                val w = lateWaiters[i]
                                                w.result = if (i == 0) bytes else bytes.copyOf()
                                                w.completed = true
                                            }
                                            pendingWaiters.removeAll(lateWaiters.toSet())
                                            stateChanged.signalAll()
                                        }
                                        putSpilloverLocked(entry.headerPos, bytes)
                                    }
                                } else {
                                    decodeChainEntry(
                                        source = src,
                                        rawInput = raw,
                                        entry = entry,
                                        decompressor = dec,
                                        out = NULL_OUTPUT_STREAM,
                                        cancelSignal = attemptCancelSignal,
                                    )
                                }
                            }

                            currentPos += entry.packedSize
                            nextListIdx = curIdx + 1
                            lastUsedMs = SystemClock.elapsedRealtime()
                            if (nextListIdx >= currentEntries.size) {
                                closeStream()
                                break
                            }
                            val shouldHandOff = stateLock.withLock {
                                ownerWaiter != null &&
                                    (ownerWaiter.completed || ownerWaiter.cancelSignal.isCancelled) &&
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
                        if (t is StaleRarCacheException && staleRetries++ < 1) {
                            continue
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
            entries: List<RarChainEntry>,
            groupEndInclusive: Long,
            attemptCancelSignal: CancelSignal,
            archiveName: String?,
            openStream: (startPos: Long, attemptCancelSignal: CancelSignal) -> Response,
        ) {
            closeStream()
            val first = entries.first()
            val rangeStart = first.payloadPos
            val cache = diskCache
            if (cache != null && entries.size > 1) {
                val effectiveEnd = maxOf(
                    groupEndInclusive,
                    entries.last().let { it.payloadPos + it.packedSize - 1L },
                )
                val totalGroupLen = (effectiveEnd - rangeStart + 1L).coerceAtLeast(1L)
                val cachedStream = cache.openCachedGroupStream(
                    url = url,
                    firstHeaderPos = firstHeaderPos,
                    rangeStart = rangeStart,
                    totalGroupLen = totalGroupLen,
                    cancelSignal = attemptCancelSignal,
                    openStream = { startPos -> openStream(startPos, attemptCancelSignal) },
                    archiveName = archiveName,
                )
                val buffered = cachedStream.source().buffer()
                response = null
                source = buffered
                rawInput = buffered.inputStream()
                decompressor = UnifiedRarDecompressor()
                currentPos = rangeStart
                nextListIdx = 0
                return
            }

            val resp = openStream(rangeStart, attemptCancelSignal)
            try {
                if (!resp.isSuccessful) {
                    throw IOException("HTTP ${resp.code} while streaming solid RAR from $rangeStart")
                }
                val contentType = resp.header("Content-Type").orEmpty()
                if (contentType.contains("text/html", ignoreCase = true)) {
                    throw IOException("Server returned HTML instead of solid RAR stream (HTTP ${resp.code})")
                }
                if (resp.code == 200 && rangeStart > 0L) {
                    throw IOException("Server ignored Range header (HTTP 200 instead of 206)")
                }
            } catch (t: Throwable) {
                resp.close()
                throw t
            }

            val bodySource = resp.body.source()
            response = resp
            source = bodySource
            rawInput = bodySource.inputStream()
            decompressor = UnifiedRarDecompressor()
            currentPos = if (resp.code == 206) rangeStart else 0L
            nextListIdx = 0
        }

        private fun putSpilloverLocked(headerPos: Long, bytes: ByteArray) {
            if (bytes.size > maxCachedEntryBytes) return
            spilloverCache.remove(headerPos)?.let { cachedBytesTotal -= it.size }
            while (cachedBytesTotal + bytes.size > maxSessionCacheBytes && spilloverCache.isNotEmpty()) {
                val oldestKey = spilloverCache.keys.first()
                spilloverCache.remove(oldestKey)?.let { cachedBytesTotal -= it.size }
            }
            if (bytes.size <= maxSessionCacheBytes) {
                spilloverCache[headerPos] = bytes
                cachedBytesTotal += bytes.size
            }
        }

        private fun closeStream() {
            val s = source
            val r = response
            response = null
            source = null
            rawInput = null
            decompressor = null
            currentPos = 0L
            if (s != null) runCatching { s.close() }
            if (r != null) runCatching { r.close() }
        }

        fun close() {
            val closeNow: Boolean
            stateLock.withLock {
                sessionClosed = true
                spilloverCache.clear()
                cachedBytesTotal = 0L
                for (w in pendingWaiters) {
                    w.error = IOException("Solid RAR session closed")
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

    companion object {
        const val DEFAULT_MAX_DISK_CACHE_BYTES = 400L * 1024L * 1024L
    }
}

private class StaleRarCacheException : IOException("Cached RAR prefix is stale")

private class RarDiskPrefixCache private constructor(
    private val cacheDir: File,
    private var maxTotalBytes: Long,
    private var maxPerArchiveBytes: Long,
) {
    data class CachedArchiveInfo(
        val key: String,
        val name: String,
        val cachedBytes: Long,
        val totalBytes: Long,
        val lastTouchedMs: Long,
    )

    private data class CacheRecord(
        val key: String,
        var archiveName: String = "",
        var committedLen: Long,
        val totalGroupLen: Long,
        var archiveSize: Long,
        var eTag: String,
        var lastModified: String,
        var activeStreams: Int = 0,
        var isWriting: Boolean = false,
        var lastTouchedMs: Long = 0L,
    )

    private val lock = ReentrantLock()
    private val records = LinkedHashMap<String, CacheRecord>(32, 0.75f, true)
    private var totalCachedBytes = 0L
    private var initialized = false

    fun setMaxTotalBytes(newMaxBytes: Long) {
        lock.withLock {
            maxTotalBytes = newMaxBytes.coerceAtLeast(0L)
            if (initialized) {
                evictIfNeededLocked(protectKey = null)
            }
        }
    }

    fun setMaxPerArchiveBytes(newMaxBytes: Long) {
        lock.withLock {
            maxPerArchiveBytes = newMaxBytes.coerceAtLeast(0L)
        }
    }

    fun clear() {
        lock.withLock {
            val it = records.entries.iterator()
            while (it.hasNext()) {
                val (_, rec) = it.next()
                runCatching { File(cacheDir, "${rec.key}.dat").delete() }
                runCatching { File(cacheDir, "${rec.key}.meta").delete() }
                if (rec.activeStreams == 0 && !rec.isWriting) {
                    it.remove()
                } else {
                    rec.committedLen = 0L
                }
            }
            totalCachedBytes = records.values.sumOf { it.committedLen }
        }
    }

    fun openCachedGroupStream(
        url: String,
        firstHeaderPos: Long,
        rangeStart: Long,
        totalGroupLen: Long,
        cancelSignal: CancelSignal? = null,
        archiveName: String? = null,
        openStream: (startPos: Long) -> Response,
    ): InputStream {
        val key = computeKey(url, firstHeaderPos, rangeStart, totalGroupLen)
        val displayName = extractDisplayName(url, firstHeaderPos, archiveName)
        val datFile = File(cacheDir, "$key.dat")
        val metaFile = File(cacheDir, "$key.meta")

        var snapshot: CacheRecord? = null
        var canWrite = false
        var opened = false

        lock.withLock {
            ensureInitializedLocked()
            val now = System.currentTimeMillis()
            var rec = records[key]
            val actualDatLen = if (datFile.isFile) datFile.length() else 0L

            if (rec != null) {
                if (rec.activeStreams == 0 && !rec.isWriting) {
                    if (actualDatLen < rec.committedLen) {
                        totalCachedBytes = (totalCachedBytes - (rec.committedLen - actualDatLen)).coerceAtLeast(0L)
                        rec.committedLen = actualDatLen
                    } else if (actualDatLen > rec.committedLen) {
                        truncateQuietly(datFile, rec.committedLen)
                    }
                    if (rec.committedLen <= 0L) {
                        totalCachedBytes = (totalCachedBytes - rec.committedLen).coerceAtLeast(0L)
                        records.remove(key)
                        metaFile.delete()
                        datFile.delete()
                        rec = null
                    }
                }
            } else if (actualDatLen > 0L || metaFile.exists()) {
                datFile.delete()
                metaFile.delete()
            }

            if (rec == null) {
                rec = CacheRecord(
                    key = key,
                    archiveName = displayName,
                    committedLen = 0L,
                    totalGroupLen = totalGroupLen,
                    archiveSize = -1L,
                    eTag = "",
                    lastModified = "",
                    lastTouchedMs = now,
                )
                records[key] = rec
            } else {
                if (rec.archiveName.isEmpty() || (isHexHashFilename(rec.archiveName) && !isHexHashFilename(displayName))) {
                    rec.archiveName = displayName
                    if (rec.committedLen > 0L) {
                        writeMetaFileAtomic(metaFile, rec)
                    }
                }
                if (rec.committedLen > 0L && now - rec.lastTouchedMs >= ATIME_TOUCH_INTERVAL_MS) {
                    rec.lastTouchedMs = now
                    try {
                        metaFile.setLastModified(now)
                    } catch (_: Exception) {
                    }
                }
                snapshot = rec.copy()
            }

            rec.activeStreams += 1
            val maxAllowed = minOf(totalGroupLen, maxTotalBytes, maxPerArchiveBytes)
            if (!rec.isWriting && rec.committedLen < maxAllowed) {
                rec.isWriting = true
                canWrite = true
            }
        }

        try {
            val stream = DiskCachedRarInputStream(
                key = key,
                displayName = displayName,
                datFile = datFile,
                metaFile = metaFile,
                rangeStart = rangeStart,
                totalGroupLen = totalGroupLen,
                initialRecord = snapshot,
                canWrite = canWrite,
                cancelSignal = cancelSignal,
                openStream = openStream,
            )
            opened = true
            return stream
        } finally {
            if (!opened) {
                releaseStream(key, releaseWriter = canWrite)
            }
        }
    }

    private fun releaseStream(key: String, releaseWriter: Boolean) {
        lock.withLock {
            val rec = records[key] ?: return
            rec.activeStreams = (rec.activeStreams - 1).coerceAtLeast(0)
            if (releaseWriter) {
                rec.isWriting = false
            }
            if (rec.committedLen <= 0L && rec.activeStreams == 0 && !rec.isWriting) {
                records.remove(key)
                File(cacheDir, "$key.dat").delete()
                File(cacheDir, "$key.meta").delete()
            } else {
                evictIfNeededLocked(protectKey = null)
            }
        }
    }

    private fun ensureInitializedLocked() {
        if (initialized) return
        initialized = true
        if (!cacheDir.exists()) return
        val files = cacheDir.listFiles() ?: return

        val loadedRecords = ArrayList<CacheRecord>()
        val validDatNames = HashSet<String>()
        for (file in files) {
            if (!file.isFile) continue
            val name = file.name
            if (name.endsWith(".tmp")) {
                file.delete()
                continue
            }
            if (!name.endsWith(".meta")) continue

            val key = name.removeSuffix(".meta")
            val datFile = File(cacheDir, "$key.dat")
            val parsed = readMetaFile(file, key)
            if (parsed == null || !datFile.isFile) {
                file.delete()
                datFile.delete()
                continue
            }

            val datLen = datFile.length()
            if (datLen < parsed.committedLen) {
                parsed.committedLen = datLen
                if (parsed.committedLen <= 0L || !writeMetaFileAtomic(file, parsed)) {
                    file.delete()
                    datFile.delete()
                    continue
                }
            } else if (datLen > parsed.committedLen) {
                truncateQuietly(datFile, parsed.committedLen)
            }

            if (parsed.committedLen <= 0L) {
                file.delete()
                datFile.delete()
                continue
            }

            parsed.lastTouchedMs = file.lastModified()
            loadedRecords.add(parsed)
            validDatNames.add(datFile.name)
        }

        for (file in files) {
            if (file.isFile && file.name.endsWith(".dat") && file.name !in validDatNames) {
                file.delete()
            }
        }

        loadedRecords.sortBy { it.lastTouchedMs }
        for (rec in loadedRecords) {
            records[rec.key] = rec
            totalCachedBytes += rec.committedLen
        }

        evictIfNeededLocked(protectKey = null)
    }

    private fun recordCommittedProgress(record: CacheRecord) {
        lock.withLock {
            ensureInitializedLocked()
            val existing = records[record.key]
            if (existing != null) {
                totalCachedBytes = (totalCachedBytes - existing.committedLen).coerceAtLeast(0L)
                if (existing.archiveName.isEmpty() && record.archiveName.isNotEmpty()) {
                    existing.archiveName = record.archiveName
                }
                existing.committedLen = record.committedLen
                existing.archiveSize = record.archiveSize
                existing.eTag = record.eTag
                existing.lastModified = record.lastModified
                existing.lastTouchedMs = System.currentTimeMillis()
                totalCachedBytes += existing.committedLen
            } else {
                val inserted = record.copy(
                    activeStreams = 0,
                    isWriting = false,
                    lastTouchedMs = System.currentTimeMillis(),
                )
                records[record.key] = inserted
                totalCachedBytes += inserted.committedLen
            }
            evictIfNeededLocked(protectKey = record.key)
        }
    }

    private fun invalidateKey(key: String) {
        lock.withLock {
            ensureInitializedLocked()
            val removed = records.remove(key)
            if (removed != null) {
                totalCachedBytes = (totalCachedBytes - removed.committedLen).coerceAtLeast(0L)
            }
            if (removed == null || (removed.activeStreams <= 1 && !removed.isWriting)) {
                File(cacheDir, "$key.dat").delete()
                File(cacheDir, "$key.meta").delete()
            }
        }
    }

    fun listCachedEntries(): List<CachedArchiveInfo> {
        lock.withLock {
            ensureInitializedLocked()
            return records.values
                .filter { it.committedLen > 0L }
                .sortedByDescending { it.lastTouchedMs }
                .map { rec ->
                    CachedArchiveInfo(
                        key = rec.key,
                        name = rec.archiveName.ifEmpty { rec.key.take(12) },
                        cachedBytes = rec.committedLen,
                        totalBytes = rec.totalGroupLen,
                        lastTouchedMs = rec.lastTouchedMs,
                    )
                }
        }
    }

    fun deleteKeys(keys: Set<String>): Int {
        if (keys.isEmpty()) return 0
        var deletedCount = 0
        lock.withLock {
            ensureInitializedLocked()
            for (key in keys) {
                val rec = records[key] ?: continue
                if (rec.activeStreams > 0 || rec.isWriting) continue
                runCatching { File(cacheDir, "$key.dat").delete() }
                runCatching { File(cacheDir, "$key.meta").delete() }
                totalCachedBytes = (totalCachedBytes - rec.committedLen).coerceAtLeast(0L)
                records.remove(key)
                deletedCount++
            }
        }
        return deletedCount
    }

    private fun evictIfNeededLocked(protectKey: String?) {
        val iter = records.entries.iterator()
        while (totalCachedBytes > maxTotalBytes && iter.hasNext()) {
            val entry = iter.next()
            val rec = entry.value
            if (entry.key == protectKey || rec.activeStreams > 0 || rec.isWriting) continue
            totalCachedBytes = (totalCachedBytes - rec.committedLen).coerceAtLeast(0L)
            File(cacheDir, "${entry.key}.dat").delete()
            File(cacheDir, "${entry.key}.meta").delete()
            iter.remove()
        }
    }

    private inner class DiskCachedRarInputStream(
        private val key: String,
        private val displayName: String,
        private val datFile: File,
        private val metaFile: File,
        private val rangeStart: Long,
        private val totalGroupLen: Long,
        initialRecord: CacheRecord?,
        private val canWrite: Boolean,
        private val cancelSignal: CancelSignal?,
        private val openStream: (startPos: Long) -> Response,
    ) : InputStream() {
        private val initialCommittedLen = initialRecord?.committedLen ?: 0L
        private val currentRecord = initialRecord?.copy() ?: CacheRecord(
            key = key,
            archiveName = displayName,
            committedLen = 0L,
            totalGroupLen = totalGroupLen,
            archiveSize = -1L,
            eTag = "",
            lastModified = "",
        )

        private var streamOffset = 0L
        private var cachedIn: InputStream? = if (initialCommittedLen > 0L) {
            try {
                BufferedInputStream(
                    BoundedInputStream(FileInputStream(datFile), initialCommittedLen, cancelSignal),
                    65_536,
                )
            } catch (_: Throwable) {
                // Fallback to streaming from byte 0 if local cache file disappeared
                streamOffset = 0L
                null
            }
        } else {
            null
        }
        private val effectiveStartOffset = if (cachedIn != null) initialCommittedLen else 0L

        private var remoteResponse: Response? = null
        private var remoteIn: InputStream? = null
        private var remoteOpened = false
        private var datOut: FileOutputStream? = null
        private var diskWriteFailed = !(canWrite && effectiveStartOffset == initialCommittedLen)
        private var closed = false

        private val writeBuf = if (!diskWriteFailed) ByteArray(65_536) else ByteArray(0)
        private var writeBufUsed = 0
        private var bytesSinceLastCommit = 0L

        override fun read(): Int {
            val one = ByteArray(1)
            val n = read(one, 0, 1)
            return if (n <= 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (streamOffset >= totalGroupLen) return -1
            cancelSignal?.checkCanceled()

            val local = cachedIn
            if (local != null && streamOffset < initialCommittedLen) {
                val maxLocal = minOf(len.toLong(), initialCommittedLen - streamOffset).toInt()
                val n = local.read(b, off, maxLocal)
                if (n > 0) {
                    streamOffset += n
                    if (streamOffset >= initialCommittedLen) {
                        closeQuietly(local)
                        cachedIn = null
                    }
                    return n
                }
                closeQuietly(local)
                cachedIn = null
                if (streamOffset >= totalGroupLen) return -1
            }

            val netIn = ensureRemoteTail() ?: return -1
            val maxNet = minOf(len.toLong(), totalGroupLen - streamOffset).toInt()
            val n = netIn.read(b, off, maxNet)
            if (n <= 0) {
                flushAndCommit(force = true)
                return -1
            }

            streamOffset += n
            appendToCache(b, off, n)
            if (streamOffset >= totalGroupLen) {
                flushAndCommit(force = true)
            }
            return n
        }

        private fun ensureRemoteTail(): InputStream? {
            if (remoteOpened) return remoteIn
            remoteOpened = true
            if (streamOffset >= totalGroupLen) return null
            cancelSignal?.checkCanceled()

            val tailStart = rangeStart + streamOffset
            val resp = openStream(tailStart)
            try {
                if (!resp.isSuccessful) {
                    throw IOException("HTTP ${resp.code} while streaming solid RAR from $tailStart")
                }
                val contentType = resp.header("Content-Type").orEmpty()
                if (contentType.contains("text/html", ignoreCase = true)) {
                    throw IOException("Server returned HTML instead of solid RAR stream (HTTP ${resp.code})")
                }
                if (resp.code == 200 && tailStart > 0L) {
                    throw IOException("Server ignored Range header (HTTP 200 instead of 206)")
                }

                val actualArchiveSize = resp.header("Content-Range")
                    ?.substringAfterLast('/', "")
                    ?.toLongOrNull()
                    ?: -1L
                val actualETag = resp.header("ETag")?.trim().orEmpty()
                val actualLastMod = resp.header("Last-Modified")?.trim().orEmpty()

                if (effectiveStartOffset > 0L) {
                    val sizeMismatch = currentRecord.archiveSize > 0L &&
                        actualArchiveSize > 0L &&
                        currentRecord.archiveSize != actualArchiveSize
                    val eTagMismatch = currentRecord.eTag.isNotEmpty() &&
                        actualETag.isNotEmpty() &&
                        currentRecord.eTag != actualETag
                    val lastModMismatch = currentRecord.lastModified.isNotEmpty() &&
                        actualLastMod.isNotEmpty() &&
                        currentRecord.lastModified != actualLastMod

                    if (sizeMismatch || eTagMismatch || lastModMismatch) {
                        invalidateKey(key)
                        throw StaleRarCacheException()
                    }
                }

                if (actualArchiveSize > 0L) currentRecord.archiveSize = actualArchiveSize
                if (actualETag.isNotEmpty()) currentRecord.eTag = actualETag
                if (actualLastMod.isNotEmpty()) currentRecord.lastModified = actualLastMod
            } catch (t: Throwable) {
                resp.close()
                throw t
            }

            remoteResponse = resp
            remoteIn = resp.body.byteStream()
            return remoteIn
        }

        private fun appendToCache(b: ByteArray, off: Int, len: Int) {
            if (!canWrite || diskWriteFailed || len <= 0) return
            val maxAllowed = minOf(totalGroupLen, maxTotalBytes, maxPerArchiveBytes)
            val alreadyWritten = streamOffset - len
            val remainingBudget = maxAllowed - alreadyWritten
            if (remainingBudget <= 0L) {
                flushAndCommit(force = true)
                diskWriteFailed = true
                closeQuietly(datOut)
                datOut = null
                return
            }
            val toCache = minOf(len.toLong(), remainingBudget).toInt()
            try {
                if (datOut == null) {
                    if (!cacheDir.exists() && !cacheDir.mkdirs() && !cacheDir.isDirectory) {
                        diskWriteFailed = true
                        return
                    }
                    datOut = FileOutputStream(datFile, true)
                }

                var srcPos = off
                var rem = toCache
                while (rem > 0) {
                    val space = writeBuf.size - writeBufUsed
                    val copyLen = minOf(rem, space)
                    System.arraycopy(b, srcPos, writeBuf, writeBufUsed, copyLen)
                    writeBufUsed += copyLen
                    srcPos += copyLen
                    rem -= copyLen

                    if (writeBufUsed == writeBuf.size) {
                        flushWriteBufferLocked()
                    }
                }

                bytesSinceLastCommit += toCache
                val cachedUpTo = alreadyWritten + toCache
                if (bytesSinceLastCommit >= COMMIT_INTERVAL_BYTES || cachedUpTo >= maxAllowed) {
                    flushAndCommit(force = true, overrideCommittedLen = cachedUpTo)
                    if (cachedUpTo >= maxAllowed) {
                        diskWriteFailed = true
                        closeQuietly(datOut)
                        datOut = null
                    }
                }
            } catch (_: IOException) {
                diskWriteFailed = true
                closeQuietly(datOut)
                datOut = null
            }
        }

        private fun flushWriteBufferLocked() {
            val out = datOut ?: return
            if (writeBufUsed > 0) {
                out.write(writeBuf, 0, writeBufUsed)
                writeBufUsed = 0
            }
        }

        private fun flushAndCommit(force: Boolean, overrideCommittedLen: Long? = null) {
            if (!canWrite || diskWriteFailed) return
            val out = datOut ?: return
            if (!force && bytesSinceLastCommit < COMMIT_INTERVAL_BYTES) return
            try {
                flushWriteBufferLocked()
                out.flush()
                out.fd.sync()
                val newCommittedLen = minOf(
                    overrideCommittedLen ?: streamOffset,
                    minOf(totalGroupLen, maxTotalBytes, maxPerArchiveBytes),
                )
                if (newCommittedLen > currentRecord.committedLen) {
                    currentRecord.committedLen = newCommittedLen
                    if (writeMetaFileAtomic(metaFile, currentRecord)) {
                        recordCommittedProgress(currentRecord)
                    } else {
                        diskWriteFailed = true
                    }
                }
                bytesSinceLastCommit = 0L
            } catch (_: IOException) {
                diskWriteFailed = true
                closeQuietly(datOut)
                datOut = null
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            closeQuietly(cachedIn)
            cachedIn = null
            try {
                flushAndCommit(force = true)
            } finally {
                closeQuietly(datOut)
                datOut = null
                closeQuietly(remoteIn)
                remoteIn = null
                try {
                    remoteResponse?.close()
                } catch (_: Exception) {
                }
                remoteResponse = null
                releaseStream(key, releaseWriter = canWrite)
            }
        }
    }

    companion object {
        private const val META_MAGIC = 0x52415243
        private const val COMMIT_INTERVAL_BYTES = 512L * 1024L
        private const val ATIME_TOUCH_INTERVAL_MS = 10_000L

        private val instancesLock = Any()
        private val instances = HashMap<String, RarDiskPrefixCache>()

        fun forDirectory(
            dir: File,
            maxTotalBytes: Long,
            maxPerArchiveBytes: Long = maxTotalBytes,
        ): RarDiskPrefixCache? {
            if (maxTotalBytes <= 0L || maxPerArchiveBytes <= 0L) return null
            val canonical = runCatching {
                dir.mkdirs()
                if (!dir.exists() || !dir.isDirectory) return null
                dir.canonicalPath
            }.getOrNull() ?: return null

            return synchronized(instancesLock) {
                instances.getOrPut(canonical) {
                    RarDiskPrefixCache(File(canonical), maxTotalBytes, maxPerArchiveBytes)
                }.also {
                    it.setMaxTotalBytes(maxTotalBytes)
                    it.setMaxPerArchiveBytes(maxPerArchiveBytes)
                }
            }
        }

        private fun computeKey(
            url: String,
            firstHeaderPos: Long,
            rangeStart: Long,
            totalGroupLen: Long,
        ): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = "$url|$firstHeaderPos|$rangeStart|$totalGroupLen".toByteArray(Charsets.UTF_8)
            val hash = digest.digest(input)
            val sb = StringBuilder(hash.size * 2)
            for (b in hash) {
                sb.append(((b.toInt() ushr 4) and 0xF).toString(16))
                sb.append((b.toInt() and 0xF).toString(16))
            }
            return sb.toString()
        }

        private fun isHexHashFilename(name: String): Boolean {
            val stem = name.substringBeforeLast('.')
            return stem.length == 64 && stem.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        }

        private fun extractDisplayName(
            url: String,
            firstHeaderPos: Long,
            explicitName: String?,
        ): String {
            val httpUrl = url.toHttpUrlOrNull()
            val baseName = explicitName?.trim()?.takeIf { it.isNotEmpty() }
                ?: httpUrl?.queryParameter("f")?.takeIf { it.isNotBlank() }
                ?: httpUrl?.fragment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                ?: httpUrl?.pathSegments?.lastOrNull { it.isNotEmpty() }
                ?: url
            return if (firstHeaderPos > 4096L) {
                "$baseName (block @${firstHeaderPos / 1024} KB)"
            } else {
                baseName
            }
        }

        private fun readMetaFile(metaFile: File, key: String): CacheRecord? {
            return try {
                val raw = metaFile.readBytes()
                if (raw.size < 38) return null
                val headerBytes = raw.copyOfRange(0, raw.size - 4)
                val storedCrc = DataInputStream(ByteArrayInputStream(raw, raw.size - 4, 4)).readInt()
                val crc = CRC32().apply { update(headerBytes) }.value.toInt()
                if (crc != storedCrc) return null

                val dis = DataInputStream(ByteArrayInputStream(headerBytes))
                val magic = dis.readInt()
                if (magic != META_MAGIC) return null

                val committedLen = dis.readLong()
                val totalGroupLen = dis.readLong()
                val archiveSize = dis.readLong()
                val eTag = dis.readUTF()
                val lastModified = dis.readUTF()
                val archiveName = dis.readUTF()
                if (committedLen <= 0L || totalGroupLen <= 0L || committedLen > totalGroupLen) return null

                CacheRecord(
                    key = key,
                    archiveName = archiveName,
                    committedLen = committedLen,
                    totalGroupLen = totalGroupLen,
                    archiveSize = archiveSize,
                    eTag = eTag,
                    lastModified = lastModified,
                )
            } catch (_: Exception) {
                null
            }
        }

        private fun writeMetaFileAtomic(metaFile: File, record: CacheRecord): Boolean {
            return try {
                val parent = metaFile.parentFile ?: return false
                if (!parent.exists() && !parent.mkdirs() && !parent.isDirectory) return false

                val baos = ByteArrayOutputStream(128)
                DataOutputStream(baos).use { dos ->
                    dos.writeInt(META_MAGIC)
                    dos.writeLong(record.committedLen)
                    dos.writeLong(record.totalGroupLen)
                    dos.writeLong(record.archiveSize)
                    dos.writeUTF(record.eTag)
                    dos.writeUTF(record.lastModified)
                    dos.writeUTF(record.archiveName.take(256))
                }
                val headerBytes = baos.toByteArray()
                val crc = CRC32().apply { update(headerBytes) }.value.toInt()

                val tmpFile = File(parent, "${metaFile.name}.${randomUUID()}.tmp")
                FileOutputStream(tmpFile).use { fos ->
                    DataOutputStream(fos).use { dos ->
                        dos.write(headerBytes)
                        dos.writeInt(crc)
                        dos.flush()
                    }
                    fos.fd.sync()
                }

                try {
                    Files.move(
                        tmpFile.toPath(),
                        metaFile.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    if (!tmpFile.renameTo(metaFile)) {
                        tmpFile.delete()
                        return false
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        private fun truncateQuietly(file: File, targetLen: Long) {
            try {
                RandomAccessFile(file, "rw").use { raf ->
                    if (raf.length() > targetLen) {
                        raf.setLength(targetLen)
                    }
                }
            } catch (_: Exception) {
            }
        }

        private fun closeQuietly(closeable: java.io.Closeable?) {
            try {
                closeable?.close()
            } catch (_: Exception) {
            }
        }
    }
}
