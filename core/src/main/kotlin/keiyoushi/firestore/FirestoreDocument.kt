package keiyoushi.firestore

import eu.kanade.tachiyomi.network.HttpException
import keiyoushi.utils.parseAs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Response
import java.io.IOException

/**
 * A Firestore document.
 *
 * @property name full resource name, `projects/<project>/databases/<database>/documents/<path>`.
 * @property fields the document's fields as plain JSON: strings, references, bytes (base64) and timestamps
 * (RFC 3339) as strings; integers and doubles as numbers, except NaN and the infinities, which stay the strings
 * Firestore sends (`"NaN"`, `"Infinity"`, `"-Infinity"`); geo points as `{"latitude", "longitude"}`; arrays and
 * maps as JSON arrays and objects. A field or map entry that is null, or of a value kind not listed here,
 * is left out, so a DTO's defaults apply; such an array element is `null`.
 */
class FirestoreDocument(val name: String, val fields: JsonObject) {
    /** The document id, the last segment of [name]. */
    val id: String get() = name.substringAfterLast('/')

    /** Decodes [fields] into [T]. */
    inline fun <reified T> fieldsAs(): T = fields.parseAs()
}

/**
 * One page of a collection.
 *
 * @property nextPageToken token for the next page, null on the last page.
 */
class FirestorePage(val documents: List<FirestoreDocument>, val nextPageToken: String?)

/**
 * An error Firestore answered with.
 *
 * @property status canonical status name, e.g. `RESOURCE_EXHAUSTED`, `PERMISSION_DENIED` or `NOT_FOUND`.
 */
class FirestoreException(val status: String, message: String) : IOException(message)

@Serializable
internal class DocumentDto(
    private val name: String,
    private val fields: Map<String, Value> = emptyMap(),
) {
    fun toDocument() = FirestoreDocument(name, fields.toJsonObject())
}

/** A Firestore typed value; one property is set, none for `nullValue` and kinds not mapped here. */
@Serializable
internal class Value(
    private val booleanValue: Boolean?,
    private val integerValue: String?,
    private val doubleValue: JsonPrimitive?,
    private val timestampValue: String?,
    private val stringValue: String?,
    private val bytesValue: String?,
    private val referenceValue: String?,
    private val geoPointValue: LatLng?,
    private val arrayValue: ArrayValue?,
    private val mapValue: MapValue?,
) {
    fun toJsonElement(): JsonElement = when {
        booleanValue != null -> JsonPrimitive(booleanValue)
        integerValue != null -> JsonPrimitive(integerValue.toLong())
        doubleValue != null -> doubleValue
        timestampValue != null -> JsonPrimitive(timestampValue)
        stringValue != null -> JsonPrimitive(stringValue)
        bytesValue != null -> JsonPrimitive(bytesValue)
        referenceValue != null -> JsonPrimitive(referenceValue)
        geoPointValue != null -> JsonObject(
            mapOf("latitude" to JsonPrimitive(geoPointValue.latitude), "longitude" to JsonPrimitive(geoPointValue.longitude)),
        )
        arrayValue != null -> JsonArray(arrayValue.values.map { it.toJsonElement() })
        mapValue != null -> mapValue.fields.toJsonObject()
        else -> JsonNull
    }
}

/** Encodes [value] as a Firestore typed value. */
internal fun firestoreValue(value: Any?): JsonObject = when (value) {
    null -> typedValue("nullValue", JsonNull)
    is Boolean -> typedValue("booleanValue", JsonPrimitive(value))
    is Int, is Long -> typedValue("integerValue", JsonPrimitive(value.toString()))
    // Proto3 JSON sends NaN and the infinities as strings
    is Double -> typedValue("doubleValue", if (value.isFinite()) JsonPrimitive(value) else JsonPrimitive(value.toString()))
    is String -> typedValue("stringValue", JsonPrimitive(value))
    is List<*> -> typedValue("arrayValue", JsonObject(mapOf("values" to JsonArray(value.map(::firestoreValue)))))
    else -> throw IllegalArgumentException("Unsupported Firestore value: ${value::class}")
}

private fun typedValue(kind: String, value: JsonElement) = JsonObject(mapOf(kind to value))

// Proto3 JSON leaves out zero coordinates
@Serializable
internal class LatLng(val latitude: Double = 0.0, val longitude: Double = 0.0)

@Serializable
internal class ArrayValue(val values: List<Value> = emptyList())

@Serializable
internal class MapValue(val fields: Map<String, Value> = emptyMap())

private fun Map<String, Value>.toJsonObject() = JsonObject(mapValues { it.value.toJsonElement() }.filterValues { it != JsonNull })

@Serializable
private class ListResponse(
    val documents: List<DocumentDto> = emptyList(),
    val nextPageToken: String?,
)

@Serializable
private class RunQueryResult(val document: DocumentDto?)

@Serializable
private class ErrorResponse(val error: ErrorBody?)

@Serializable
private class ErrorBody(val message: String, val status: String)

internal fun Response.throwIfError(): Response {
    if (isSuccessful) return this
    if (body.contentType()?.subtype != "json") {
        close()
        throw HttpException(code)
    }
    // runQuery wraps its error in an array
    val error = parseAs<JsonElement>()
        .let { body -> ((body as? JsonArray)?.firstOrNull() ?: body) as? JsonObject }
        ?.parseAs<ErrorResponse>()?.error
        ?: throw HttpException(code)
    throw FirestoreException(error.status, error.message)
}

/**
 * Reads a Firestore document from this REST response, for an interceptor that fetched a [Firestore.documentUrl]
 * itself. Closes the response.
 *
 * @throws FirestoreException when Firestore answered with an error.
 * @throws HttpException on another non-2xx response.
 * @throws kotlinx.serialization.SerializationException when an error body is malformed.
 */
fun Response.parseAsFirestoreDocument(): FirestoreDocument = throwIfError().parseAs<DocumentDto>().toDocument()

internal fun Response.toPage(): FirestorePage = throwIfError().parseAs<ListResponse>()
    .let { page -> FirestorePage(page.documents.map { it.toDocument() }, page.nextPageToken) }

internal fun Response.toQueryDocuments(): List<FirestoreDocument> = throwIfError().parseAs<List<RunQueryResult>>()
    .mapNotNull { it.document?.toDocument() }
