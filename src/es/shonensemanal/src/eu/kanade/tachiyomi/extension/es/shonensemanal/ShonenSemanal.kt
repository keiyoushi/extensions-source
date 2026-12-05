package eu.kanade.tachiyomi.extension.es.shonensemanal

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class ShonenSemanal : KeiSource() {

    private val redirectClient by lazy { client.newBuilder().followRedirects(false).build() }

    private val siteHost get() = baseUrl.toHttpUrl().host

    override suspend fun getPopularManga(page: Int): MangasPage = MangasPage(catalog().map { it.toSManga() }, false)

    override suspend fun getLatestUpdates(page: Int): MangasPage {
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
        return getMangaUpdate(
            SManga.create().apply { this.url = "/manga/$slug" },
            emptyList(),
            fetchDetails = true,
            fetchChapters = false,
        ).manga
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchMangaDetails(manga) else manga },
        chapters = { if (fetchChapters) fetchChapterList(manga) else chapters },
    )

    // The site keeps manga details only in the homepage catalog
    private suspend fun fetchMangaDetails(manga: SManga): SManga {
        val slug = manga.url.substringAfterLast('/')
        val entry = catalog().firstOrNull { it.slug == slug } ?: throw Exception("El manga ya no está en el sitio")
        return entry.toSManga()
    }

    private suspend fun fetchChapterList(manga: SManga): List<SChapter> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return document.select("a.manga-chapter-card").map { card ->
            SChapter.create().apply {
                name = "${card.attr("data-chapter")} ${card.attr("data-title")}"
                chapter_number = card.attr("data-sort-order").toFloat()
                setUrlWithoutDomain(card.absUrl("href"))
            }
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
        if (!response.isSuccessful) throw HttpException(response.code)
        return response.use { it.asJsoup() }.select("img.page-img").mapIndexed { index, image ->
            Page(index, imageUrl = image.attr("abs:data-src"))
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(GenreFilter())

    private suspend fun catalog(): List<MangaDto> = client.get(baseUrl, Fetch.DOCUMENT).asJsoup().extractCatalog()
}
