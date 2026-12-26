package eu.kanade.tachiyomi.multisrc.zonatmo

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

abstract class Zonatmo : KeiSource() {

    /** The hosts of the site and of its mirrors, without "www.". */
    protected open val hosts get() = setOf(baseUrl.toHttpUrl().host)

    private val apiUrl get() = "$baseUrl/wp-api/api"

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$apiUrl/tops/views/month".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("postsPerPage", "50")
            .build()
        return getMangaList(url)
    }

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", getFilterList(null))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$apiUrl/listing/manga".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("postsPerPage", "30")
            .addQueryParameter("search", query)
        for (filter in filters) {
            when (filter) {
                is SortFilter -> url.addQueryParameter("orderBy", filter.orderBy).addQueryParameter("order", filter.order)
                is TermFilter -> filter.state.filter { it.state }.flatMap { it.ids }.forEach { url.addQueryParameter(filter.parameter, it.toString()) }
                is EroticFilter -> if (!filter.isIgnored()) url.addQueryParameter("erotic", if (filter.isIncluded()) "1" else "0")
                else -> {}
            }
        }
        return getMangaList(url.build())
    }

    private suspend fun getMangaList(url: HttpUrl): MangasPage {
        val list = client.get(url, Fetch.XHR).parseAs<DataDto<ListDto<MangaDto>>>().data
        return MangasPage(list.items.map { it.toSManga(baseUrl) }, list.pagination.hasNext)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") !in hosts || url.pathSegments[0] != "manga") return null
        // Slugs keep their percent-encoding
        val slug = url.encodedPathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.url}"

    // The site's own related series are picked at random
    override val supportRelatedMangasBySearch get() = true

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        manga = { if (fetchDetails) getMangaDetails(manga.url) else manga },
        chapters = { if (fetchChapters) getChapterList(manga.url) else chapters },
    )

    private suspend fun getMangaDetails(slug: String) = client.get("$apiUrl/single/manga/$slug", Fetch.XHR)
        .parseAs<DataDto<MangaDto>>().data.toSManga(baseUrl)

    private suspend fun getChapterList(mangaSlug: String): List<SChapter> = coroutineScope {
        val firstPage = getChapterPage(mangaSlug, 1)
        val nextPages = (2..firstPage.pagination.totalPages).map { async { getChapterPage(mangaSlug, it) } }.awaitAll()
        (listOf(firstPage) + nextPages).flatMap { it.items }.map { it.toSChapter(mangaSlug) }
    }

    private suspend fun getChapterPage(mangaSlug: String, page: Int) = client.get("$apiUrl/single/manga/$mangaSlug/chapters?page=$page&order=desc", Fetch.XHR)
        .parseAs<DataDto<ListDto<ChapterDto>>>().data

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get("$apiUrl/single/manga/${chapter.url}", Fetch.XHR)
        .parseAs<DataDto<ReaderDto>>().data.chapter.toPages()

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter(),
        TermFilter("Géneros", "genres[]", GENRES),
        TermFilter("Tipo", "type[]", TYPES),
        TermFilter("Demografía", "demography[]", DEMOGRAPHIES),
        TermFilter("Estado", "status[]", STATUSES),
        EroticFilter(),
    )
}
