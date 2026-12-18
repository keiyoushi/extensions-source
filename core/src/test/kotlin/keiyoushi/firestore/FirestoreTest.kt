package keiyoushi.firestore

import eu.kanade.tachiyomi.network.HttpException
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.BeforeClass
import org.junit.Test
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import java.io.IOException
import java.io.StringReader

class FirestoreTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun setUp() {
            // jsonInstance = Injekt.get(); the app's configuration.
            Injekt.addSingleton(
                Json {
                    ignoreUnknownKeys = true
                    explicitNulls = false
                },
            )
        }
    }

    private fun resource(name: String) = javaClass.getResource("/firestore/$name")!!.readText()

    private fun response(code: Int, body: String, contentType: String = "application/json") = Response.Builder()
        .request(Request.Builder().url("https://firestore.googleapis.com/").build())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("")
        .body(body.toResponseBody(contentType.toMediaType()))
        .build()

    private fun assertJson(expected: String, actual: String) = assertEquals(expected.parseAs<JsonElement>(), actual.parseAs<JsonElement>())

    @Test
    fun decodesEveryValueKind() {
        val document = response(200, resource("document.json")).parseAsFirestoreDocument()
        assertEquals("projects/p/databases/(default)/documents/manga/abc", document.name)
        assertEquals("abc", document.id)
        assertJson(
            """
            {
              "string": "text", "emptyString": "", "integer": 1788599577846, "negative": -3,
              "double": 9.5, "wholeDouble": 2.0, "nan": "NaN", "infinity": "Infinity", "negativeInfinity": "-Infinity",
              "true": true, "false": false,
              "timestamp": "2026-11-30T10:51:10.932Z", "reference": "projects/p/databases/(default)/documents/manga/x",
              "bytes": "aGVsbG8=", "geo": {"latitude": 1.5, "longitude": -2.25}, "geoZero": {"latitude": 0.0, "longitude": 0.0},
              "array": ["a", 1, [true, null], {"k": "v"}], "emptyArray": [],
              "map": {"nested": {"deep": [1.25]}, "n": 7}, "emptyMap": {}
            }
            """,
            document.fields.toString(),
        )
    }

    @Serializable
    class Manga(val string: String, val integer: Long, val double: Double, val array: List<JsonElement>, val timestamp: String)

    @Test
    fun fieldsAsDto() {
        val manga = response(200, resource("document.json")).parseAsFirestoreDocument().fieldsAs<Manga>()
        assertEquals("text", manga.string)
        assertEquals(1788599577846, manga.integer)
        assertEquals(9.5, manga.double, 0.0)
        assertEquals(4, manga.array.size)
        assertEquals("2026-11-30T10:51:10.932Z", manga.timestamp)
    }

    @Serializable
    class Genres(val genres: List<String> = emptyList(), val author: String? = null, val tags: List<String?>)

    @Test
    fun nullFieldsUseDtoDefaults() {
        val genres = response(
            200,
            """{"name":"projects/p/databases/(default)/documents/m/1","fields":{"genres":{"nullValue":null},"author":{"nullValue":null},
            "tags":{"arrayValue":{"values":[{"stringValue":"a"},{"nullValue":null}]}}}}""",
        ).parseAsFirestoreDocument().fieldsAs<Genres>()
        assertEquals(emptyList<String>(), genres.genres)
        assertNull(genres.author)
        assertEquals(listOf("a", null), genres.tags)
    }

    @Test
    fun emptyDocumentHasNoFields() {
        val document = response(200, """{"name":"projects/p/databases/(default)/documents/a/b","createTime":"2026-01-01T00:00:00Z"}""").parseAsFirestoreDocument()
        assertEquals(0, document.fields.size)
    }

    @Test
    fun parsesListPages() {
        val page = response(
            200,
            """
            {"documents":[
              {"name":"projects/p/databases/(default)/documents/c/1","fields":{"a":{"stringValue":"x"}}},
              {"name":"projects/p/databases/(default)/documents/c/2","fields":{"a":{"stringValue":"y"}}}
            ],"nextPageToken":"tok"}
            """,
        ).toPage()
        assertEquals(listOf("1", "2"), page.documents.map { it.id })
        assertEquals("tok", page.nextPageToken)

        val empty = response(200, "{}").toPage()
        assertEquals(0, empty.documents.size)
        assertNull(empty.nextPageToken)
    }

    @Test
    fun parsesRunQueryResults() {
        val documents = response(
            200,
            """
            [
              {"document":{"name":"projects/p/databases/(default)/documents/c/1","fields":{"n":{"integerValue":"1"}}},"readTime":"2026-12-01T00:00:00Z"},
              {"readTime":"2026-12-01T00:00:00Z","skippedResults":3},
              {"document":{"name":"projects/p/databases/(default)/documents/c/2","fields":{"n":{"integerValue":"2"}}},"readTime":"2026-12-01T00:00:00Z"}
            ]
            """,
        ).toQueryDocuments()
        assertEquals(listOf("1", "2"), documents.map { it.id })

        assertEquals(0, response(200, """[{"readTime":"2026-12-01T00:00:00Z"}]""").toQueryDocuments().size)
    }

    @Test
    fun errorBodiesThrowFirestoreException() {
        val quota = assertThrows(FirestoreException::class.java) {
            response(429, """{"error":{"code":429,"message":"Quota exceeded.","status":"RESOURCE_EXHAUSTED"}}""").parseAsFirestoreDocument()
        }
        assertEquals("RESOURCE_EXHAUSTED", quota.status)
        assertEquals("Quota exceeded.", quota.message)

        val index = assertThrows(FirestoreException::class.java) {
            response(400, """[{"error":{"code":400,"message":"The query requires an index.","status":"FAILED_PRECONDITION"}}]""").toQueryDocuments()
        }
        assertEquals("FAILED_PRECONDITION", index.status)

        val missing = assertThrows(FirestoreException::class.java) {
            response(404, """{"error":{"code":404,"message":"Document not found","status":"NOT_FOUND"}}""").toPage()
        }
        assertEquals("NOT_FOUND", missing.status)
    }

    @Test
    fun otherErrorBodiesThrowHttpException() {
        val html = assertThrows(HttpException::class.java) {
            response(502, "<!DOCTYPE html><html><title>Error 502 (Server Error)!!1</title></html>", "text/html; charset=UTF-8").parseAsFirestoreDocument()
        }
        assertEquals(502, html.code)
        val noError = assertThrows(HttpException::class.java) { response(503, """{"message":"unavailable"}""").toPage() }
        assertEquals(503, noError.code)
    }

    @Test
    fun fieldFilters() {
        val cases = listOf(
            structuredQuery("c") { where(eq("s", "x")) } to """{"fieldFilter":{"field":{"fieldPath":"s"},"op":"EQUAL","value":{"stringValue":"x"}}}""",
            structuredQuery("c") { where(ne("i", 5)) } to """{"fieldFilter":{"field":{"fieldPath":"i"},"op":"NOT_EQUAL","value":{"integerValue":"5"}}}""",
            structuredQuery("c") { where(lt("l", 1788599577846)) } to """{"fieldFilter":{"field":{"fieldPath":"l"},"op":"LESS_THAN","value":{"integerValue":"1788599577846"}}}""",
            structuredQuery("c") { where(le("d", 1.5)) } to """{"fieldFilter":{"field":{"fieldPath":"d"},"op":"LESS_THAN_OR_EQUAL","value":{"doubleValue":1.5}}}""",
            structuredQuery("c") { where(gt("b", true)) } to """{"fieldFilter":{"field":{"fieldPath":"b"},"op":"GREATER_THAN","value":{"booleanValue":true}}}""",
            structuredQuery("c") { where(ge("n", null)) } to """{"fieldFilter":{"field":{"fieldPath":"n"},"op":"GREATER_THAN_OR_EQUAL","value":{"nullValue":null}}}""",
            structuredQuery("c") { where(eq("nan", Double.NaN)) } to """{"fieldFilter":{"field":{"fieldPath":"nan"},"op":"EQUAL","value":{"doubleValue":"NaN"}}}""",
            structuredQuery("c") { where(arrayContains("tags", "a")) } to """{"fieldFilter":{"field":{"fieldPath":"tags"},"op":"ARRAY_CONTAINS","value":{"stringValue":"a"}}}""",
            structuredQuery("c") { where(arrayContainsAny("tags", listOf("a", 1))) } to
                """{"fieldFilter":{"field":{"fieldPath":"tags"},"op":"ARRAY_CONTAINS_ANY","value":{"arrayValue":{"values":[{"stringValue":"a"},{"integerValue":"1"}]}}}}""",
            structuredQuery("c") { where(isIn("s", listOf("a", null))) } to
                """{"fieldFilter":{"field":{"fieldPath":"s"},"op":"IN","value":{"arrayValue":{"values":[{"stringValue":"a"},{"nullValue":null}]}}}}""",
            structuredQuery("c") { where(notIn("s", listOf(listOf(1.0)))) } to
                """{"fieldFilter":{"field":{"fieldPath":"s"},"op":"NOT_IN","value":{"arrayValue":{"values":[{"arrayValue":{"values":[{"doubleValue":1.0}]}}]}}}}""",
        )
        for ((query, where) in cases) {
            assertJson("""{"from":[{"collectionId":"c"}],"where":$where}""", query.toJsonString())
        }
    }

    @Test
    fun unaryFilters() {
        val cases = listOf(
            structuredQuery("c") { where(isNull("f")) } to "IS_NULL",
            structuredQuery("c") { where(isNotNull("f")) } to "IS_NOT_NULL",
            structuredQuery("c") { where(isNaN("f")) } to "IS_NAN",
            structuredQuery("c") { where(isNotNaN("f")) } to "IS_NOT_NAN",
        )
        for ((query, op) in cases) {
            assertJson("""{"from":[{"collectionId":"c"}],"where":{"unaryFilter":{"op":"$op","field":{"fieldPath":"f"}}}}""", query.toJsonString())
        }
    }

    @Test
    fun compositeQuery() {
        val query = structuredQuery("manga") {
            select("title", "cover")
            where(and(eq("type", "manga"), or(ge("title", "a"), le("title", "a"))))
            orderBy("updatedAt", descending = true)
            orderBy("__name__")
            offset(50)
            limit(50)
        }
        assertJson(
            """
            {
              "select": {"fields": [{"fieldPath": "title"}, {"fieldPath": "cover"}]},
              "from": [{"collectionId": "manga"}],
              "where": {"compositeFilter": {"op": "AND", "filters": [
                {"fieldFilter": {"field": {"fieldPath": "type"}, "op": "EQUAL", "value": {"stringValue": "manga"}}},
                {"compositeFilter": {"op": "OR", "filters": [
                  {"fieldFilter": {"field": {"fieldPath": "title"}, "op": "GREATER_THAN_OR_EQUAL", "value": {"stringValue": "a"}}},
                  {"fieldFilter": {"field": {"fieldPath": "title"}, "op": "LESS_THAN_OR_EQUAL", "value": {"stringValue": "a"}}}
                ]}}
              ]}},
              "orderBy": [
                {"field": {"fieldPath": "updatedAt"}, "direction": "DESCENDING"},
                {"field": {"fieldPath": "__name__"}, "direction": "ASCENDING"}
              ],
              "offset": 50,
              "limit": 50
            }
            """,
            query.toJsonString(),
        )
        assertJson("""{"structuredQuery":{"from":[{"collectionId":"c"}]}}""", RunQueryRequest(structuredQuery("c")).toJsonString())
    }

    @Test
    fun urls() {
        val firestore = Firestore("mikoroku", apiKey = "KEY", client = { OkHttpClient() }, headers = { Headers.headersOf() })
        assertEquals(
            "https://firestore.googleapis.com/v1/projects/mikoroku/databases/(default)/documents/manga/a%20b?key=KEY&mask.fieldPaths=title&mask.fieldPaths=cover",
            firestore.documentUrl("manga/a b", listOf("title", "cover")).toString(),
        )
        assertEquals(
            "https://firestore.googleapis.com/v1/projects/p/databases/(default)/documents/images/1",
            Firestore("p", client = { OkHttpClient() }, headers = { Headers.headersOf() }).documentUrl("images/1").toString(),
        )
    }

    @Test
    fun listenTargets() {
        val database = "projects/mikoroku/databases/(default)"
        assertJson(
            """{"database":"$database","addTarget":{"targetId":1,"query":{"parent":"$database/documents/manga/x","structuredQuery":{"from":[{"collectionId":"chapterLinks"}]}}}}""",
            ListenRequest(database, ListenTarget.query("manga/x", structuredQuery("chapterLinks")).toAddTarget(database, 1)).toJsonString(),
        )
        assertJson(
            """{"database":"$database","addTarget":{"targetId":2,"query":{"parent":"$database/documents","structuredQuery":{"from":[{"collectionId":"manga"}]}}}}""",
            ListenRequest(database, ListenTarget.query("", structuredQuery("manga")).toAddTarget(database, 2)).toJsonString(),
        )
        assertJson(
            """{"database":"$database","addTarget":{"targetId":3,"documents":{"documents":["$database/documents/manga/x"]}}}""",
            ListenRequest(database, ListenTarget.document("manga/x").toAddTarget(database, 3)).toJsonString(),
        )
    }

    @Test
    fun readsListenBackchannel() {
        // Several chunks; the first chapter title has non-ASCII and a surrogate pair, so its chunk's length is in UTF-16 units
        val documents = readListenStream(StringReader(resource("listen_backchannel.txt")), listOf(1, 2))
        val prefix = "projects/demo/databases/(default)/documents/series/sample-series/"
        assertEquals(listOf("chapters/1", "chapters/2", "chapterLinks/link-1", "chapterLinks/link-2"), documents.map { it.name.removePrefix(prefix) })

        val chapter = documents.first().fields
        assertEquals("第1話 – Café ☕ \uD83D\uDE42", chapter["title"]!!.parseAs<String>())
        assertEquals(1788599577847, chapter["date"]!!.parseAs<Long>())
        assertEquals(false, chapter["isDraft"]!!.parseAs<Boolean>())
        assertEquals(2, chapter["images"]!!.parseAs<List<String>>().size)
    }

    @Test
    fun listenStreamEndingEarlyThrows() {
        // target 3 never turns CURRENT
        assertThrows(IOException::class.java) {
            readListenStream(StringReader(resource("listen_backchannel.txt")), listOf(1, 2, 3))
        }
    }

    @Test
    fun listenRemovedTargetThrows() {
        val chunk = """[[1,[{"targetChange":{"targetChangeType":"REMOVE","targetIds":[1],"cause":{"code":7,"message":"Missing or insufficient permissions."}}}]]]"""
        val error = assertThrows(FirestoreException::class.java) {
            readListenStream(StringReader("${chunk.length}\n$chunk"), listOf(1))
        }
        assertEquals("PERMISSION_DENIED", error.status)
        assertEquals("Missing or insufficient permissions.", error.message)

        val noCause = """[[1,[{"targetChange":{"targetChangeType":"REMOVE","targetIds":[1]}}]]]"""
        assertEquals(
            "UNKNOWN",
            assertThrows(FirestoreException::class.java) { readListenStream(StringReader("${noCause.length}\n$noCause"), listOf(1)) }.status,
        )
    }

    @Test
    fun listenLengthsCountUtf16Units() {
        val chunk = """[[1,[{"documentChange":{"document":{"name":"projects/p/databases/(default)/documents/c/1","fields":{"t":{"stringValue":"日本語 😀"}}},"targetIds":[1]}}]],[2,[{"targetChange":{"targetChangeType":"CURRENT","targetIds":[1]}}]]]"""
        val documents = readListenStream(StringReader("${chunk.length}\n$chunk"), listOf(1))
        assertEquals("日本語 😀", documents.single().fields["t"]!!.parseAs<String>())
    }
}
