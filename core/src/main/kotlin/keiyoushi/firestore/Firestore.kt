package keiyoushi.firestore

import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.utils.get
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.random.Random

/**
 * A site's Firestore database, read anonymously through the REST API or the web SDK's Listen channel.
 *
 * Document and collection paths are relative to the database's `documents` root, e.g. `manga/<id>/chapters`.
 *
 * ```kotlin
 * private val firestore = Firestore(PROJECT_ID, apiKey = API_KEY, client = { client }, headers = { headers })
 *
 * val manga = firestore.getDocument("manga/$id").fieldsAs<MangaDto>()
 * ```
 *
 * @param projectId Firebase project id.
 * @param apiKey web API key of the site's Firebase config, if the project requires one.
 * @param appId web app id of the site's Firebase config (`1:...:web:...`), sent on [listen] when set.
 * @param client returns the client requests go through; called on each request.
 * @param headers returns the headers for a call that doesn't pass its own; called once per such call.
 */
class Firestore(
    private val projectId: String,
    private val apiKey: String? = null,
    private val appId: String? = null,
    private val client: () -> OkHttpClient,
    private val headers: () -> Headers,
) {
    private val database = "projects/$projectId/databases/(default)"

    private val channelHeaders = buildString {
        append("X-Goog-Api-Client:gl-js/ fire/13.0.0\r\nContent-Type:text/plain\r\n")
        appId?.let { append("X-Firebase-GMPID:$it\r\n") }
        apiKey?.let { append("x-goog-api-key:$it\r\n") }
    }

    /**
     * REST URL of the document or collection at [path].
     *
     * @param mask field paths to return; empty returns every field.
     */
    fun documentUrl(path: String, mask: List<String> = emptyList()): HttpUrl = restUrl(documentsPath(path))
        .apply { mask.forEach { addQueryParameter("mask.fieldPaths", it) } }
        .build()

    /**
     * Fetches the document at [path].
     *
     * @param mask field paths to return; empty returns every field.
     * @throws FirestoreException when Firestore answers with an error, `NOT_FOUND` for a missing document.
     * @throws eu.kanade.tachiyomi.network.HttpException on another non-2xx response.
     * @throws kotlinx.serialization.SerializationException when an error body is malformed.
     */
    suspend fun getDocument(
        path: String,
        mask: List<String> = emptyList(),
        headers: Headers = this.headers(),
    ): FirestoreDocument = client().get(documentUrl(path, mask), headers, Fetch.XHR, ensureSuccess = false).parseAsFirestoreDocument()

    /**
     * Fetches one page of the collection at [path].
     *
     * @param pageSize maximum number of documents; Firestore's default when null.
     * @param pageToken [FirestorePage.nextPageToken] of the previous page.
     * @param orderBy fields to order by, as Firestore takes them (`"updatedAt desc"`); document id order when null.
     * @param mask field paths to return; empty returns every field.
     * @throws FirestoreException when Firestore answers with an error.
     * @throws eu.kanade.tachiyomi.network.HttpException on another non-2xx response.
     * @throws kotlinx.serialization.SerializationException when an error body is malformed.
     */
    suspend fun listDocuments(
        path: String,
        pageSize: Int? = null,
        pageToken: String? = null,
        orderBy: String? = null,
        mask: List<String> = emptyList(),
        headers: Headers = this.headers(),
    ): FirestorePage {
        val url = documentUrl(path, mask).newBuilder()
            .apply {
                pageSize?.let { addQueryParameter("pageSize", it.toString()) }
                pageToken?.let { addQueryParameter("pageToken", it) }
                orderBy?.let { addQueryParameter("orderBy", it) }
            }
            .build()
        return client().get(url, headers, Fetch.XHR, ensureSuccess = false).toPage()
    }

    /**
     * Fetches every document of the collection at [path], one [listDocuments] request per page.
     *
     * @param pageSize documents per request; Firestore's default when null.
     * @param orderBy fields to order by, as Firestore takes them (`"updatedAt desc"`); document id order when null.
     * @param mask field paths to return; empty returns every field.
     * @throws FirestoreException when Firestore answers with an error.
     * @throws eu.kanade.tachiyomi.network.HttpException on another non-2xx response.
     * @throws kotlinx.serialization.SerializationException when an error body is malformed.
     */
    suspend fun listAllDocuments(
        path: String,
        pageSize: Int? = null,
        orderBy: String? = null,
        mask: List<String> = emptyList(),
        headers: Headers = this.headers(),
    ): List<FirestoreDocument> = buildList {
        var pageToken: String? = null
        do {
            val page = listDocuments(path, pageSize, pageToken, orderBy, mask, headers)
            addAll(page.documents)
            pageToken = page.nextPageToken
        } while (pageToken != null)
    }

    /**
     * Runs [query] over the collections under [parent].
     *
     * @param parent document whose subcollections are queried; the database root when empty.
     * @return the matching documents in query order.
     * @throws FirestoreException when Firestore answers with an error, e.g. `FAILED_PRECONDITION` for a query
     * that needs an index the project doesn't have.
     * @throws eu.kanade.tachiyomi.network.HttpException on another non-2xx response.
     * @throws kotlinx.serialization.SerializationException when an error body is malformed.
     */
    suspend fun runQuery(
        query: StructuredQuery,
        parent: String = "",
        headers: Headers = this.headers(),
    ): List<FirestoreDocument> {
        val url = restUrl("${documentsPath(parent)}:runQuery").build()
        val body = RunQueryRequest(query).toJsonRequestBody()
        return client().post(url, headers, Fetch.XHR, body, ensureSuccess = false).toQueryDocuments()
    }

    /**
     * Reads [targets] through the Listen channel of Firebase's web SDK, which keeps working for a project whose REST
     * quota is spent (REST answers `RESOURCE_EXHAUSTED`).
     *
     * @return every document the targets matched once all of them are current, in arrival order.
     * @throws FirestoreException when Firestore refuses the channel or removes a target.
     * @throws eu.kanade.tachiyomi.network.HttpException on another non-2xx response.
     * @throws kotlinx.serialization.SerializationException when an error body is malformed.
     * @throws java.io.IOException when the channel closes before every target is current.
     */
    suspend fun listen(targets: List<ListenTarget>, headers: Headers = this.headers()): List<FirestoreDocument> {
        val body = FormBody.Builder()
            .add("headers", channelHeaders)
            .add("count", targets.size.toString())
            .add("ofs", "0")
            .apply {
                targets.forEachIndexed { index, target ->
                    add("req${index}___data__", ListenRequest(database, target.toAddTarget(database, index + 1)).toJsonString())
                }
            }
            .build()
        // WebChannel parameters as the web SDK sends them
        val openUrl = channelUrl()
            .addQueryParameter("RID", Random.nextInt(10000, 100000).toString())
            .addQueryParameter("CVER", "22")
            .addQueryParameter("X-HTTP-Session-Id", "gsessionid")
            .addQueryParameter("zx", zx())
            .addQueryParameter("t", "1")
            .build()
        val (gsessionId, sessionId) = client().post(openUrl, headers, Fetch.XHR, body, ensureSuccess = false)
            .throwIfError()
            .use { response ->
                // <length>\n[[0,["c","<session id>",...]]]
                val sessionId = response.body.source().run {
                    readUtf8Line()
                    inputStream().parseAs<JsonElement>()
                }[0]!![1]!![1]!!.string
                response.header("X-HTTP-Session-Id")!! to sessionId
            }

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
        return client().get(backchannelUrl, headers, Fetch.XHR, CacheControl.FORCE_NETWORK, ensureSuccess = false)
            .throwIfError()
            .use { readListenStream(it.body.charStream(), 1..targets.size) }
    }

    private fun restUrl(path: String): HttpUrl.Builder = REST_URL.toHttpUrl().newBuilder()
        .addPathSegments("$database/$path")
        .apply { apiKey?.let { addQueryParameter("key", it) } }

    private fun channelUrl(): HttpUrl.Builder = LISTEN_URL.toHttpUrl().newBuilder()
        .addQueryParameter("VER", "8")
        .addEncodedQueryParameter("database", database.replace("/", "%2F"))

    private fun zx() = CharArray(12) { ZX_CHARS.random() }.concatToString()
}

/** The REST path of [path] under the database: its `documents` root when empty. */
internal fun documentsPath(path: String) = if (path.isEmpty()) "documents" else "documents/$path"

private const val REST_URL = "https://firestore.googleapis.com/v1"
private const val LISTEN_URL = "https://firestore.googleapis.com/google.firestore.v1.Firestore/Listen/channel"
private const val ZX_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789"
