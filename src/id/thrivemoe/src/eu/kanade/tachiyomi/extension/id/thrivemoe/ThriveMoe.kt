package eu.kanade.tachiyomi.extension.id.thrivemoe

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
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstance
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class ThriveMoe : KeiSource() {
    override val altTitlesHeading = "Judul Alternatif"
    override val linksHeading = "Tautan"

    private val cdnUrl get() = "https://cdn.${baseUrl.toHttpUrl().host}"

    override suspend fun getPopularMangaList(page: Int): MangasPage = getHome().terpopuler.toMangasPage()

    override suspend fun getLatestMangaList(page: Int): MangasPage = getHome().terbaru.toMangasPage()

    private suspend fun getHome() = client.get(baseUrl, Fetch.DOCUMENT).extractNextJs<HomeDto>()!!

    private fun List<MangaDto>.toMangasPage() = MangasPage(map { it.toSManga(cdnUrl) }, false)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotEmpty()) {
            val url = baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("api/search")
                .addQueryParameter("q", query)
                .build()
            val result = client.get(url, Fetch.XHR.from("/search")).parseAs<SearchDto>()
            return result.res.toMangasPage()
        }

        val genre = filters.firstInstance<GenreFilter>().slug ?: return getPopularMangaList(page)
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("genre")
            .addPathSegment(genre)
            .apply { if (page > 1) addQueryParameter("page", page.toString()) }
            .build()
        val result = client.get(url, Fetch.DOCUMENT).extractNextJs<GenreDto>()!!
        return MangasPage(result.data.map { it.toSManga(cdnUrl) }, result.page < result.maxPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.size < 2) return null
        val id = when (url.pathSegments[0]) {
            "title" -> url.pathSegments[1]
            "read" -> client.get(url, Fetch.DOCUMENT).extractNextJs<ReadDto>()!!.mangaId
            else -> return null
        }
        return getTitle(id).toSManga(cdnUrl)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/title/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val title = getTitle(manga.url)
        return SMangaUpdate(title.toSManga(cdnUrl), title.chapters.map { it.toSChapter() })
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = getTitle(manga.url).rec.map { it.toSManga(cdnUrl) }

    private suspend fun getTitle(id: String) = client.get("$baseUrl/title/$id", Fetch.DOCUMENT).extractNextJs<TitleDto>()!!

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/read/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val read = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).extractNextJs<ReadDto>()!!
        return read.imageUrls(cdnUrl).mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(GenreFilter())
}
