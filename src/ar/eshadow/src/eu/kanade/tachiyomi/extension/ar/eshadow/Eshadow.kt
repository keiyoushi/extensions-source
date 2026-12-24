package eu.kanade.tachiyomi.extension.ar.eshadow

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.get
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class Eshadow : KeiSource() {

    override suspend fun getPopularMangaList(page: Int) = getMangaList("popular")

    override suspend fun getLatestMangaList(page: Int) = getMangaList("updated")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangaList(
        filters.firstInstanceOrNull<OrderFilter>()?.value.orEmpty(),
        query,
        filters.firstInstanceOrNull<StatusFilter>()?.value.orEmpty(),
    )

    // The API gives the whole catalogue at once, last updated first
    private suspend fun getMangaList(order: String, query: String = "", status: String = ""): MangasPage {
        val url = "$baseUrl/api/manga".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("status", status)
            .build()
        val mangas = client.get(url, Fetch.XHR).parseAs<MangaList>().sorted(order)
        return MangasPage(mangas.map { it.toSManga(baseUrl) }, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host) return null
        val (type, slug) = url.pathSegments.takeIf { it.size > 1 } ?: return null
        if (type !in LINK_TYPES || slug.isEmpty()) return null
        val manga = SManga(url = "", title = "", memo = buildJsonObject { put("slug", slug) })
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    private val SManga.slug get() = memo["slug"]!!.string.let { OLD_SLUGS[it] ?: it }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.slug}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        // By slug: the new site doesn't know the ids of the entries saved from eshadow.net
        val details = client.get("$baseUrl/api/manga/${manga.slug}", Fetch.XHR).parseAs<MangaDetails>().manga
        return SMangaUpdate(details.toSManga(baseUrl), details.toSChapterList())
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/read/${chapter.memo["slug"]?.string ?: chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // Chapters saved from eshadow.net hold their page links, still online
        val images = chapter.memo["pages"]?.parseAs<List<String>>()
            ?: client.get("$baseUrl/api/chapters/${chapter.url}", Fetch.XHR).parseAs<ChapterDetails>().chapter.pages.map { baseUrl + it }
        return images.mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(OrderFilter(), StatusFilter())

    companion object {
        private val LINK_TYPES = setOf("manga", "read")

        // Slugs that changed between eshadow.net and shadowss.net
        private val OLD_SLUGS = mapOf(
            "manga" to "boruto-two-blue-vortex",
            "boruto-two-blue-vortex-english" to "boruto-two-blue-vortex",
        )
    }
}
