package eu.kanade.tachiyomi.extension.pt.xxxyaoi

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
class PageRead(
    val check: Boolean = false,
    val status: Int?,
    val title: String?,
    val result: PageDocument?,
    val finished: List<FinishedRequest> = emptyList(),
)

@Serializable
class FinishedRequest(val url: String, val ago: Int)

@Serializable
class PageDocument(
    val url: String,
    val html: String,
    val session: Map<String, String> = emptyMap(),
    val lists: List<ReaderData> = emptyList(),
    val pageUrl: String?,
    val reload: Boolean = false,
)

/** A reader's page list [data] with the shift and mask its page urls are decoded with, per byte index. */
@Serializable
class ReaderData(val data: JsonObject, val terms: List<List<Int>>)

@Serializable
class Genre(val name: String, val slug: String)
