package keiyoushi.utils

import keiyoushi.utils.protobuf.ProtobufSinkEncoder
import keiyoushi.utils.protobuf.ProtobufSinkWriter
import keiyoushi.utils.protobuf.ProtobufSourceDecoder
import keiyoushi.utils.protobuf.ProtobufSourceReader
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.serializer
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okio.BufferedSink
import okio.BufferedSource
import okio.Source
import okio.buffer
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.io.encoding.Base64

/**
 * The app's shared [ProtoBuf]. Default for the `ByteArray` and Base64 helpers in this file; the streaming helpers
 * (`BufferedSource`/`BufferedSink`/`Response`/`ResponseBody`, [toRequestBodyProto]) use their own codec and ignore it.
 * Declare a separate instance only for a configuration this one lacks.
 */
val protoInstance: ProtoBuf = Injekt.get()

val PROTOBUF_MEDIA_TYPE = "application/protobuf".toMediaType()

@PublishedApi
internal fun <T> BufferedSource.decodeProto(strategy: DeserializationStrategy<T>, byteCount: Long): T = ProtobufSourceDecoder(ProtobufSourceReader(this, byteCount), strategy.descriptor, pendingRoot = true).decodeSerializableValue(strategy)

@PublishedApi
internal fun <T> BufferedSink.encodeProto(strategy: SerializationStrategy<T>, value: T, encodeDefaults: Boolean) = ProtobufSinkEncoder(ProtobufSinkWriter(this), strategy.descriptor, encodeDefaults, pendingRoot = true).encodeSerializableValue(strategy, value)

/**
 * Decodes a [ByteArray] into an object of type [T] using Protobuf deserialization.
 *
 * @param proto The [ProtoBuf] instance to use for deserialization.
 */
inline fun <reified T> ByteArray.decodeProto(proto: ProtoBuf = protoInstance): T = proto.decodeFromByteArray<T>(this)

/**
 * Encodes the object into a [ByteArray] using Protobuf serialization.
 *
 * @param proto The [ProtoBuf] instance to use for serialization.
 */
inline fun <reified T : Any> T.encodeProto(proto: ProtoBuf = protoInstance): ByteArray = proto.encodeToByteArray(this)

/**
 * Decodes this [BufferedSource] into an object of type [T] using Protobuf deserialization.
 * Does not close the source.
 *
 * Uses the built-in streaming codec, not [protoInstance]. Honours `@ProtoNumber` and `@ProtoType` on properties and
 * packed or unpacked repeated fields; skips unknown fields. Enum values are read as the entry's ordinal; `@ProtoNumber` on
 * enum entries is ignored. No serializers module: contextual serializers are unavailable.
 *
 * @param byteCount Limits decoding to the first [byteCount] bytes. Defaults to `-1`, meaning the message ends where the source does.
 * @throws java.io.IOException on malformed input, or if [T] contains a map or a polymorphic (including `@ProtoOneOf`) property
 * @throws kotlinx.serialization.SerializationException if a required field is missing or an enum number has no entry
 */
inline fun <reified T> BufferedSource.decodeProto(byteCount: Long = -1L): T = decodeProto(serializer<T>(), byteCount)

/**
 * Encodes [value] into this [BufferedSink] using Protobuf serialization.
 *
 * Uses the built-in streaming codec, not [protoInstance]. Honours `@ProtoNumber`, `@ProtoType`, `@ProtoPacked` and
 * `@ProtoOneOf` on properties. Enum values are written as the entry's ordinal; `@ProtoNumber` on enum entries is ignored.
 * No serializers module. Maps aren't supported: they are written wrong, without an error.
 *
 * @param encodeDefaults Whether properties still holding their default value are encoded.
 * @throws java.io.IOException if [value] contains a polymorphic property without `@ProtoOneOf`
 */
inline fun <reified T> BufferedSink.encodeProto(value: T, encodeDefaults: Boolean = false) = encodeProto(serializer<T>(), value, encodeDefaults)

/**
 * Parses the response body into an object of type [T] using Protobuf deserialization.
 *
 * The response is automatically closed after reading. Decodes with [BufferedSource.decodeProto]; does not check the
 * status code.
 */
inline fun <reified T> Response.parseAsProto(): T = use { it.body.source().decodeProto<T>() }

/**
 * Parses the response body into an object of type [T] using Protobuf deserialization.
 *
 * The response is automatically closed after reading. Decodes with [BufferedSource.decodeProto]; does not check the
 * status code.
 *
 * @param transform A function to transform the raw [BufferedSource] before it is decoded, e.g. to skip a length prefix
 * or wrap a decompressor.
 */
inline fun <reified T> Response.parseAsProto(transform: (BufferedSource) -> Source): T = use { transform(it.body.source()).buffer().decodeProto<T>() }

/**
 * Parses this [ResponseBody] into an object of type [T] using Protobuf deserialization.
 *
 * The body is automatically closed after reading.
 */
inline fun <reified T> ResponseBody.parseAsProto(): T = use { it.source().decodeProto<T>() }

/**
 * Encodes the object into a Protobuf [RequestBody] with the given [mediaType].
 *
 * The body is encoded with [BufferedSink.encodeProto] directly into the request sink, so [RequestBody.contentLength]
 * returns `-1` and it is sent chunked.
 *
 * @param mediaType The [MediaType] to use for the request body. Defaults to [PROTOBUF_MEDIA_TYPE] (`application/protobuf`).
 * @param encodeDefaults Whether properties still holding their default value are encoded.
 */
inline fun <reified T : Any> T.toRequestBodyProto(mediaType: MediaType = PROTOBUF_MEDIA_TYPE, encodeDefaults: Boolean = false): RequestBody {
    val value = this
    val strategy = serializer<T>()
    return object : RequestBody() {
        override fun contentType(): MediaType = mediaType
        override fun contentLength(): Long = -1
        override fun writeTo(sink: BufferedSink) = sink.encodeProto(strategy, value, encodeDefaults)
    }
}

/**
 * Decodes a Base64-encoded string into an object of type [T] using Protobuf deserialization.
 *
 * The string uses the standard alphabet, not the URL-safe one. Padding is optional and line breaks are ignored.
 *
 * @param proto The [ProtoBuf] instance to use for deserialization.
 * @throws IllegalArgumentException if this is not valid Base64
 */
inline fun <reified T> String.decodeProtoBase64(proto: ProtoBuf = protoInstance): T = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(this).decodeProto(proto)

/**
 * Encodes the object to a Protobuf [ByteArray] and returns it as a Base64-encoded string.
 *
 * The resulting string uses the standard alphabet, with padding and without line breaks.
 *
 * @param proto The [ProtoBuf] instance to use for serialization.
 */
inline fun <reified T : Any> T.encodeProtoBase64(proto: ProtoBuf = protoInstance): String = Base64.encode(encodeProto(proto))
