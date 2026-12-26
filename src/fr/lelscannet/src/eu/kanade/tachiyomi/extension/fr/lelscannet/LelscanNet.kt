package eu.kanade.tachiyomi.extension.fr.lelscannet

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
import keiyoushi.utils.tryParseDate
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.format.DateTimeFormatter

@Source
abstract class LelscanNet : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getCatalogue().toMangasPage()

    override suspend fun getLatestMangaList(page: Int): MangasPage = getCatalogue().sortedByDescending { it.date }.toMangasPage()

    // The site has no search request, its search box filters this same list
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getCatalogue()
        .filter { it.name.contains(query.trim(), ignoreCase = true) }
        .toMangasPage()

    private suspend fun getCatalogue() = client.get("$baseUrl/api/mangas.php", Fetch.XHR).parseAs<CatalogueDto>().mangas

    private fun List<MangaDto>.toMangasPage() = MangasPage(map { it.toSManga(baseUrl.toHttpUrl()) }, false)

    override fun getMangaUrl(manga: SManga) = "$baseUrl/${manga.url}/"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val slug = url.pathSegments[0]
        if (url.host != baseUrl.toHttpUrl().host || slug.isEmpty()) return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = SManga(
                url = manga.url,
                title = document.selectFirst("h1")!!.text(),
                thumbnailUrl = document.selectFirst(".hero-cover img")?.absUrl("src"),
            ),
            chapters = document.select("li.chap").map {
                SChapter(
                    url = it.selectFirst("a")!!.absUrl("href").toHttpUrl().encodedPath.trim('/'),
                    name = it.selectFirst(".chap-num")!!.text(),
                    number = it.attr("data-c").toDouble(),
                    dateUpload = DateTimeFormatter.ISO_LOCAL_DATE.tryParseDate(it.selectFirst("time")?.attr("datetime")),
                )
            },
        )
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/${chapter.url}/"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = getChapterUrl(chapter).toHttpUrl()
        val reader = client.get(url, Fetch.DOCUMENT).asJsoup().selectFirst("#reader-data")!!.data().parseAs<ReaderDto>()
        return reader.pages.mapIndexed { index, page -> Page(index, imageUrl = url.resolve(page.src)!!.toString()) }
    }
}
