package eu.kanade.tachiyomi.extension.en.allporncomic

import eu.kanade.tachiyomi.multisrc.madara.GenreRoute
import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class AllPornComic : MadaraNoAjax() {
    override val mangaSubString = "porncomic"
    override val supportsPostId = false

    override val archiveUrlSelector = ".mdr-cg-title a, .mdr-sr-title a, .post-title a"
    override val mangaDetailsSelectorThumbnail = ".mdr-ci-cover img"
    override val mangaDetailsSelectorStatus = ".mdr-ci-pill[class*=status-]"
    override val mangaDetailsSelectorGenre = ".mdr-ci-details dt:contains(Genre) + dd a"
    override val mangaDetailsSelectorArtist = ".mdr-ci-details dt:contains(Artist) + dd a"
    override val chapterNameSelector = ".mdr-ct-name"

    override fun searchCardSelector() = ".mdr-sr-card"

    // A query only reaches here with a genre; the genre archive drops relevance order, the search form keeps it
    override fun archiveUrlBuilder(page: Int, order: String, path: String, query: String): HttpUrl.Builder {
        if (query.isBlank()) return super.archiveUrlBuilder(page, order, path, query)
        return searchUrlBuilder(page, query).apply {
            addQueryParameter("genre[]", path.trimEnd('/').substringAfterLast('/'))
            if (order.isNotBlank()) addQueryParameter(orderQueryParameter, order)
        }
    }

    // Rows are [id, name, count, url]
    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/wp-json/madara-child/v1/genres", Fetch.XHR)
        .parseAs<List<JsonArray>>()
        .map {
            val path = it[3].jsonPrimitive.content.toHttpUrl().encodedPath
            GenreRoute(it[1].jsonPrimitive.content, path.trimEnd('/').substringAfterLast('/'), path)
        }
        .toJsonElement()
}
