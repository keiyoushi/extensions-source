package keiyoushi.utils

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull

/**
 * Returns the member [key] of this object, or null when this is Kotlin `null` or has no such member. Replaces
 * `jsonObject["key"]?.jsonPrimitive?.content` chains; a chain stays nullable, so end it with a null-safe accessor or `!!`:
 *
 * ```kotlin
 * val title = root["data"]["title"]!!.string
 * val subtitle = root["data"]["subtitle"]?.stringOrNull
 * ```
 *
 * @throws IllegalArgumentException when this is not a [JsonObject], a JSON `null` included.
 */
operator fun JsonElement?.get(key: String): JsonElement? = this?.jsonObject?.get(key)

/**
 * Returns the element at [index] of this array, or null when this is null.
 *
 * @throws IllegalArgumentException when this is not a [JsonArray].
 * @throws IndexOutOfBoundsException when [index] is out of range.
 */
operator fun JsonElement?.get(index: Int): JsonElement? = this?.jsonArray?.get(index)

/** This element as a [JsonObject]; throws [IllegalArgumentException] when it is not one. */
val JsonElement.obj: JsonObject get() = jsonObject

/** This element as a [JsonArray]; throws [IllegalArgumentException] when it is not one. */
val JsonElement.array: JsonArray get() = jsonArray

/**
 * The content of this primitive, unquoted; JSON `null` gives the string `"null"`. Throws [IllegalArgumentException] when
 * this is an object or array.
 */
val JsonElement.string: String get() = jsonPrimitive.content

/** As [string], but null for JSON `null`. */
val JsonElement.stringOrNull: String? get() = jsonPrimitive.contentOrNull

/**
 * This primitive as an [Int], quoted or not. Throws [NumberFormatException] when it is not one, [IllegalArgumentException]
 * when this is an object or array.
 */
val JsonElement.int: Int get() = jsonPrimitive.int

/** This primitive as an [Int], or null when it is not one. Throws [IllegalArgumentException] when this is an object or array. */
val JsonElement.intOrNull: Int? get() = jsonPrimitive.intOrNull

/** As [int], for [Long]. */
val JsonElement.long: Long get() = jsonPrimitive.long

/** As [intOrNull], for [Long]. */
val JsonElement.longOrNull: Long? get() = jsonPrimitive.longOrNull

/**
 * This primitive as a [Boolean] (`true`/`false`, case-insensitive). Throws [IllegalStateException] when it is not one,
 * [IllegalArgumentException] when this is an object or array.
 */
val JsonElement.boolean: Boolean get() = jsonPrimitive.boolean

/**
 * This primitive as a [Boolean] (`true`/`false`, case-insensitive), or null when it is not one. Throws
 * [IllegalArgumentException] when this is an object or array.
 */
val JsonElement.booleanOrNull: Boolean? get() = jsonPrimitive.booleanOrNull

/**
 * The content of the primitive at [key]. Throws [NoSuchElementException] when [key] is absent and
 * [IllegalArgumentException] when its value is an object or array.
 */
fun JsonObject.getString(key: String): String = getValue(key).jsonPrimitive.content

/**
 * The content of the primitive at [key], or null when [key] is absent or JSON `null`. Throws [IllegalArgumentException]
 * when its value is an object or array.
 */
fun JsonObject.getStringOrNull(key: String): String? = get(key)?.jsonPrimitive?.contentOrNull

/** The [Int] at [key]; failures as [getString], plus [NumberFormatException] when the value is not an [Int]. */
fun JsonObject.getInt(key: String): Int = getValue(key).jsonPrimitive.int

/**
 * The [Int] at [key], or null when [key] is absent or the value is not an [Int]. Throws [IllegalArgumentException] when
 * the value is an object or array.
 */
fun JsonObject.getIntOrNull(key: String): Int? = get(key)?.jsonPrimitive?.intOrNull

/** As [getInt], for [Long]. */
fun JsonObject.getLong(key: String): Long = getValue(key).jsonPrimitive.long

/** As [getIntOrNull], for [Long]. */
fun JsonObject.getLongOrNull(key: String): Long? = get(key)?.jsonPrimitive?.longOrNull

/** The [Boolean] at [key]; failures as [getString], plus [IllegalStateException] when the value is not `true`/`false`. */
fun JsonObject.getBoolean(key: String): Boolean = getValue(key).jsonPrimitive.boolean

/**
 * The [Boolean] at [key], or null when [key] is absent or the value is not `true`/`false`. Throws
 * [IllegalArgumentException] when the value is an object or array.
 */
fun JsonObject.getBooleanOrNull(key: String): Boolean? = get(key)?.jsonPrimitive?.booleanOrNull

/** The array at [key]. Throws [NoSuchElementException] when [key] is absent, [IllegalArgumentException] when it is no array. */
fun JsonObject.getArray(key: String): JsonArray = getValue(key).jsonArray

/** The array at [key], or null when [key] is absent. Throws [IllegalArgumentException] when the value is no array. */
fun JsonObject.getArrayOrNull(key: String): JsonArray? = get(key)?.jsonArray

/** The object at [key]. Throws [NoSuchElementException] when [key] is absent, [IllegalArgumentException] when it is no object. */
fun JsonObject.getObject(key: String): JsonObject = getValue(key).jsonObject

/** The object at [key], or null when [key] is absent. Throws [IllegalArgumentException] when the value is no object. */
fun JsonObject.getObjectOrNull(key: String): JsonObject? = get(key)?.jsonObject
