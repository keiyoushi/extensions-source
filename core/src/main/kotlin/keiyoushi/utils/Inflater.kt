package keiyoushi.utils

import okio.Buffer
import okio.InflaterSource
import okio.Source
import java.util.zip.Inflater

/**
 * Inflates this source, returning the decompressed bytes in a [Buffer]. The source is read fully and closed.
 *
 * @param nowrap `true` for a raw DEFLATE stream, `false` (default) for zlib
 * @return a [Buffer] holding the decompressed bytes
 * @throws java.io.IOException on corrupt data; [java.io.EOFException] if the stream ends early
 */
fun Source.inflate(nowrap: Boolean = false): Buffer = InflaterSource(this, Inflater(nowrap)).use { Buffer().apply { writeAll(it) } }

/**
 * Inflates this byte array and returns the decompressed bytes.
 *
 * @param nowrap `true` for a raw DEFLATE stream, `false` (default) for zlib
 * @return the decompressed bytes
 * @throws java.io.IOException as [Source.inflate]
 */
fun ByteArray.inflate(nowrap: Boolean = false): ByteArray = Buffer().write(this).inflate(nowrap).readByteArray()
