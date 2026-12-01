package eu.kanade.tachiyomi.extension.id.mikoroku

import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.utils.get
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.CacheControl
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.random.Random

// Firestore WebChannel Listen, the transport of the site's Firebase SDK (its REST API answers 429)
context(source: HttpSource)
internal suspend fun OkHttpClient.listen(targets: List<ListenTarget>): List<FirestoreDocument> {
    val body = FormBody.Builder()
        .add("headers", CHANNEL_HEADERS)
        .add("count", targets.size.toString())
        .add("ofs", "0")
        .apply {
            targets.forEachIndexed { index, target ->
                add("req${index}___data__", ListenRequest(DATABASE, target).toJsonString())
            }
        }
        .build()
    val openUrl = channelUrl()
        .addQueryParameter("RID", Random.nextInt(10000, 100000).toString())
        .addQueryParameter("CVER", "22")
        .addQueryParameter("X-HTTP-Session-Id", "gsessionid")
        .addQueryParameter("zx", zx())
        .addQueryParameter("t", "1")
        .build()
    val open = this.post(openUrl, Fetch.XHR, body)
    val gsessionId = open.header("X-HTTP-Session-Id")!!
    // <length>\n[[0,["c","<session id>",...]]]
    val sessionId = open.body.source().run {
        readUtf8Line()
        inputStream().parseAs<JsonElement>()
    }[0]!![1]!![1]!!.string

    val backchannelUrl = channelUrl()
        .addQueryParameter("gsessionid", gsessionId)
        .addQueryParameter("RID", "rpc")
        .addQueryParameter("SID", sessionId)
        .addQueryParameter("AID", "0")
        .addQueryParameter("CI", "0")
        .addQueryParameter("TYPE", "xmlhttp")
        .addQueryParameter("zx", zx())
        .addQueryParameter("t", "1")
        .build()
    return this.get(backchannelUrl, Fetch.XHR, cacheControl = CacheControl.FORCE_NETWORK).use { response ->
        val reader = response.body.charStream()
        val pending = targets.mapTo(mutableSetOf()) { it.targetId }
        val documents = mutableListOf<FirestoreDocument>()
        // Length-prefixed chunks (length in UTF-16 units) until every target is CURRENT
        while (pending.isNotEmpty()) {
            val length = buildString {
                while (true) {
                    val char = reader.read()
                    if (char == -1 || char == '\n'.code) break
                    append(char.toChar())
                }
            }.toIntOrNull() ?: throw Exception(LOAD_ERROR)
            val chunk = CharArray(length)
            var read = 0
            while (read < length) {
                val count = reader.read(chunk, read, length - read)
                if (count == -1) throw Exception(LOAD_ERROR)
                read += count
            }
            for (event in String(chunk).parseAs<List<JsonArray>>().flatMap { it[1] as JsonArray }) {
                if (event !is JsonObject) continue
                val change = event.parseAs<ListenEvent>()
                change.documentChange?.let { documents += it.document }
                when (change.targetChange?.targetChangeType) {
                    "CURRENT" -> pending -= change.targetChange.targetIds.toSet()
                    "REMOVE" -> throw Exception(LOAD_ERROR)
                }
            }
        }
        documents
    }
}

private fun channelUrl(): HttpUrl.Builder = LISTEN_URL.toHttpUrl().newBuilder()
    .addQueryParameter("VER", "8")
    .addEncodedQueryParameter("database", DATABASE.replace("/", "%2F"))

private fun zx() = String(CharArray(12) { ZX_CHARS.random() })

@Serializable
private class ListenRequest(val database: String, val addTarget: ListenTarget)

@Serializable
internal class ListenTarget private constructor(
    val targetId: Int,
    private val query: QueryTarget? = null,
    private val documents: DocumentsTarget? = null,
) {
    companion object {
        fun collection(targetId: Int, parent: String, collectionId: String) = ListenTarget(
            targetId,
            query = QueryTarget("$DATABASE/documents/$parent", StructuredQuery(listOf(CollectionSelector(collectionId)), orderBy = listOf(Order(FieldReference("__name__"))))),
        )

        fun updatedSince(targetId: Int, field: String, since: Long) = ListenTarget(
            targetId,
            query = QueryTarget(
                "$DATABASE/documents",
                StructuredQuery(
                    from = listOf(CollectionSelector("manga")),
                    where = QueryFilter(FieldFilter(FieldReference(field), "GREATER_THAN", IntegerValue(since.toString()))),
                    orderBy = listOf(Order(FieldReference(field)), Order(FieldReference("__name__"))),
                ),
            ),
        )

        fun document(targetId: Int, path: String) = ListenTarget(targetId, documents = DocumentsTarget(listOf("$DATABASE/documents/$path")))
    }
}

@Serializable
private class QueryTarget(val parent: String, val structuredQuery: StructuredQuery)

@Serializable
private class StructuredQuery(
    val from: List<CollectionSelector>,
    val where: QueryFilter? = null,
    val orderBy: List<Order>,
)

@Serializable
private class CollectionSelector(val collectionId: String)

@Serializable
private class QueryFilter(val fieldFilter: FieldFilter)

@Serializable
private class FieldFilter(val field: FieldReference, val op: String, val value: IntegerValue)

@Serializable
private class IntegerValue(val integerValue: String)

@Serializable
private class Order(val field: FieldReference)

@Serializable
private class FieldReference(val fieldPath: String)

@Serializable
private class DocumentsTarget(val documents: List<String>)

@Serializable
class FirestoreDocument(
    val name: String,
    private val fields: Map<String, FirestoreValue> = emptyMap(),
) {
    val id get() = name.substringAfterLast('/')

    inline fun <reified T> fieldsAs(): T = fieldsJson().parseAs()

    fun toManga(): MangaDto = JsonObject(fieldsJson() + ("slug" to JsonPrimitive(id))).parseAs()

    fun fieldsJson() = JsonObject(fields.mapValues { it.value.toJsonElement() })
}

@Serializable
class FirestoreValue(
    private val stringValue: String?,
    private val integerValue: Long?,
    private val doubleValue: Double?,
    private val booleanValue: Boolean?,
    private val arrayValue: FirestoreArray?,
    private val mapValue: FirestoreMap?,
) {
    fun toJsonElement(): JsonElement = when {
        stringValue != null -> JsonPrimitive(stringValue)
        integerValue != null -> JsonPrimitive(integerValue)
        doubleValue != null -> JsonPrimitive(doubleValue)
        booleanValue != null -> JsonPrimitive(booleanValue)
        arrayValue != null -> JsonArray(arrayValue.values.map { it.toJsonElement() })
        mapValue != null -> JsonObject(mapValue.fields.mapValues { it.value.toJsonElement() })
        else -> JsonNull
    }
}

@Serializable
class FirestoreArray(val values: List<FirestoreValue> = emptyList())

@Serializable
class FirestoreMap(val fields: Map<String, FirestoreValue> = emptyMap())

@Serializable
private class ListenEvent(
    val targetChange: TargetChange?,
    val documentChange: DocumentChange?,
)

@Serializable
private class TargetChange(
    val targetChangeType: String?,
    val targetIds: List<Int> = emptyList(),
)

@Serializable
private class DocumentChange(val document: FirestoreDocument)

private const val DATABASE = "projects/mikoroku/databases/(default)"
private const val LISTEN_URL = "https://firestore.googleapis.com/google.firestore.v1.Firestore/Listen/channel"
private const val LOAD_ERROR = "Server tidak merespons, coba lagi"
private const val ZX_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789"

// The site's Firebase web config, sent the way its SDK sends it
private const val CHANNEL_HEADERS = "X-Goog-Api-Client:gl-js/ fire/13.0.0\r\nContent-Type:text/plain\r\n" +
    "X-Firebase-GMPID:1:271920446600:web:974b11c707ebc11a7bf33d\r\nx-goog-api-key:AIzaSyAi8z8oGGNJSNe87UVWh3FagJZSy_uhuoI\r\n"
