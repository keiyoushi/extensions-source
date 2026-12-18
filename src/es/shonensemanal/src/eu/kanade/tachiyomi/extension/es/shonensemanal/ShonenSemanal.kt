package eu.kanade.tachiyomi.extension.es.shonensemanal

import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class ShonenSemanal : KeiSource() {

    private val redirectClient by lazy { client.newBuilder().followRedirects(false).build() }

    private val siteHost get() = baseUrl.toHttpUrl().host

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(catalog().map { it.toSManga() }, false)

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        val entries = document.extractCatalog().associateBy { it.slug }
        val mangas = document.select("#latestCarousel .carousel-item[data-manga-slug]").mapNotNull { card ->
            entries[card.attr("data-manga-slug")]?.toSManga()
        }
        return MangasPage(mangas, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genre = filters.firstInstanceOrNull<GenreFilter>()?.genre
        val search = query.trim().lowercase()
        val mangas = catalog()
            .filter { genre == null || it.genreName == genre }
            .filter { search.isEmpty() || it.name.lowercase().contains(search) }
            .map { it.toSManga() }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != siteHost) return null
        val segments = url.pathSegments
        if (segments.firstOrNull() != "manga") return null
        val slug = segments.getOrNull(1) ?: return null
        return fetchMangaDetails(slug)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchMangaDetails(getMangaUrl(manga).toHttpUrl().pathSegments.last()) else manga },
        chapters = { if (fetchChapters) fetchChapterList(manga) else chapters },
    )

    // The site keeps manga details only in the homepage catalog
    private suspend fun fetchMangaDetails(slug: String): SManga {
        val entry = catalog().firstOrNull { it.slug == slug } ?: throw Exception("El manga ya no está en el sitio")
        return entry.toSManga()
    }

    private suspend fun fetchChapterList(manga: SManga): List<SChapter> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return document.select("a.manga-chapter-card").map { card ->
            SChapter(
                url = card.absUrl("href").toHttpUrl().encodedPath,
                name = "${card.attr("data-chapter")} ${card.attr("data-title")}",
                chapterNumber = card.attr("data-sort-order").toFloat(),
            )
        }.reversed()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // Some chapters are published on partner sites and redirect there, and those hosts
        // terminate the TLS of anything that isn't a browser
        val response = redirectClient.get(getChapterUrl(chapter), Fetch.DOCUMENT, ensureSuccess = false)
        val location = response.header("Location")
        if (location != null) {
            response.close()
            val target = getChapterUrl(chapter).toHttpUrl().resolve(location)
            if (target?.host != siteHost) {
                throw Exception("Este capítulo se publica en otro sitio. Ábrelo en el WebView para leerlo.")
            }
            return emptyList()
        }
        val document = response.use {
            if (!it.isSuccessful) throw HttpException(it.code)
            it.asJsoup()
        }
        val images = document.select("img.page-img").map { it.absUrl("data-src") }
        val music = document.selectFirst("#chapter-reader[data-chapter]")?.attr("data-chapter")
            ?.parseAs<ReaderChapterDto>()
            ?.trackPerPage(images.size)
        return images.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl, musicKey = music?.get(index))
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(GenreFilter())

    private suspend fun catalog(): List<MangaDto> = client.get(baseUrl, Fetch.DOCUMENT).asJsoup().extractCatalog()
}
