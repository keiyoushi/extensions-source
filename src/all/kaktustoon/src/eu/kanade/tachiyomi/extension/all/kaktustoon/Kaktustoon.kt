package eu.kanade.tachiyomi.extension.all.kaktustoon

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class Kaktustoon : KeiSource() {

    private val siteLang get() = lang.substringBefore("-")

    // Turkish is the site's default language and has no path prefix
    override fun getHomeUrl(): String = if (siteLang == "tr") baseUrl else "$baseUrl/$siteLang"

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get(getHomeUrl(), Fetch.DOCUMENT).asJsoup()
        val mangas = document.selectFirst("div:has(> div > svg.lucide-flame) + div")!!.children().map { card ->
            val link = card.selectFirst("h3 a")!!
            SManga(
                url = link.absUrl("href").toHttpUrl().pathSegments.last(),
                title = link.text(),
                thumbnailUrl = card.selectFirst("img")?.absUrl("src")?.let(::resizedCover),
            )
        }
        return MangasPage(mangas, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val normalizedQuery = query.trim().normalize()
        val mangas = client.get(apiUrl(), Fetch.XHR).parseAs<List<SeriesDto>>()
            .filter { it.matches(normalizedQuery) }
            .map { it.toSManga(baseUrl) }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val catalogue = "${getHomeUrl()}/anime".toHttpUrl()
        val prefix = catalogue.pathSegments
        if (url.host != catalogue.host || url.pathSegments.take(prefix.size) != prefix) return null
        val slug = url.pathSegments.getOrNull(prefix.size)?.ifEmpty { null } ?: return null
        return getSeries(slug).toSManga(baseUrl).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = "${getHomeUrl()}/anime/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = getSeries(manga.url)
        val label = if (siteLang == "tr") "Bölüm" else "Capítulo"
        return SMangaUpdate(series.toSManga(baseUrl), series.toSChapterList(label))
    }

    private suspend fun getSeries(slug: String): SeriesDto = client.get(apiUrl(slug), Fetch.XHR).parseAs()

    override fun getChapterUrl(chapter: SChapter): String = "${getHomeUrl()}/anime/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (series, slug) = chapter.url.split("/")
        return client.get(apiUrl(series, "chapters", slug), Fetch.XHR)
            .parseAs<ChapterPagesDto>()
            .toPageList(baseUrl)
    }

    private fun apiUrl(vararg segments: String): HttpUrl = "$baseUrl/api/public/series".toHttpUrl().newBuilder().apply {
        segments.forEach(::addPathSegment)
        addQueryParameter("lang", siteLang)
    }.build()
}
