package keiyoushi.utils

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.okio.decodeFromBufferedSource
import kotlinx.serialization.serializer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import okio.buffer
import okio.source
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.InputStream

/**
 * The app's shared [Json] (`ignoreUnknownKeys = true`, `explicitNulls = false`), the default of every helper in this file.
 * Declare another instance only for a configuration this one lacks (e.g. `isLenient`, custom serializers).
 */
val jsonInstance: Json = Injekt.get()

/** The `application/json` media type. */
val JSON_MEDIA_TYPE = "application/json".toMediaType()

/**
 * Parses JSON string into an object of type [T].
 *
 * @throws kotlinx.serialization.SerializationException on malformed JSON or input that doesn't match [T].
 */
inline fun <reified T> String.parseAs(json: Json = jsonInstance): T = json.decodeFromString(serializer(), this)

/**
 * Parses JSON string into an object of type [T], applying a [transform] function to the string before parsing.
 *
 * @param json The [Json] instance to use for deserialization.
 * @param transform A function to transform the original JSON string before it is parsed, e.g. to strip a JSONP callback.
 */
inline fun <reified T> String.parseAs(json: Json = jsonInstance, transform: (String) -> String): T = transform(this).parseAs(json)

/**
 * Parses the response body into an object of type [T].
 * Stream-decodes the body and closes the response; does not check the status code.
 * Replaces `body.string()` followed by a parse.
 */
inline fun <reified T> Response.parseAs(json: Json = jsonInstance): T = use {
    json.decodeFromBufferedSource(serializer(), it.body.source())
}

/**
 * Parses the response body into an object of type [T], applying a transformation to the raw JSON string before parsing.
 * Reads the whole body into a string and closes the response.
 *
 * @param json The [Json] instance to use for parsing. Defaults to the injected instance.
 * @param transform A function to transform the JSON string before it's decoded.
 */
inline fun <reified T> Response.parseAs(json: Json = jsonInstance, transform: (String) -> String): T = use {
    it.body.string().parseAs(json, transform)
}

/**
 * Parses a [JsonElement] into an object of type [T].
 *
 * @param json The [Json] instance to use for parsing. Defaults to the injected instance.
 */
inline fun <reified T> JsonElement.parseAs(json: Json = jsonInstance): T = json.decodeFromJsonElement(serializer(), this)

/**
 * Parses a [BufferedSource] into an object of type [T] and closes the source.
 *
 * @param json The [Json] instance to use for parsing. Defaults to the injected instance.
 */
inline fun <reified T> BufferedSource.parseAs(json: Json = jsonInstance): T = use {
    json.decodeFromBufferedSource(serializer(), it)
}

/**
 * Parses a [InputStream] into an object of type [T].
 * Stream-decodes it and closes the stream.
 *
 * @param json The [Json] instance to use for parsing. Defaults to the injected instance.
 */
inline fun <reified T> InputStream.parseAs(json: Json = jsonInstance): T = use {
    json.decodeFromBufferedSource(serializer(), it.source().buffer())
}

/**
 * Serializes the object to a JSON string.
 */
inline fun <reified T> T.toJsonString(json: Json = jsonInstance): String = json.encodeToString(serializer(), this)

/**
 * Encodes the object to a [RequestBody] with content type `application/json; charset=utf-8`.
 * Takes a `@Serializable` request class in place of a `buildJsonObject` payload.
 */
inline fun <reified T> T.toJsonRequestBody(json: Json = jsonInstance): RequestBody = toJsonString(json).toRequestBody(JSON_MEDIA_TYPE)

/**
 * Encodes the object to a [JsonElement].
 */
inline fun <reified T> T.toJsonElement(json: Json = jsonInstance): JsonElement = json.encodeToJsonElement(serializer(), this)
