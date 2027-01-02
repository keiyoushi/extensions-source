package eu.kanade.tachiyomi.extension.de.nichtlustig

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class Nichtlustig : KeiSource() {

    private val jsonHeaders: Headers get() = headersBuilder().set("Accept", "application/json").build()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        addInterceptor(CoverInterceptor())
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(listOf(buildManga(fetchCartoonList())), false)

    override suspend fun getLatestMangaList(page: Int): MangasPage = MangasPage(listOf(buildManga(fetchCartoonList())), false)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val cartoons = fetchCartoonList()
        val q = query.trim().lowercase()
        val matches = q.isEmpty() || SERIES_TITLE.lowercase().contains(q) || cartoons.any { it.matches(q) }
        return MangasPage(if (matches) listOf(buildManga(cartoons)) else emptyList(), false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        if (segments.isEmpty() || segments[0] != "nichtlustig") return null
        return buildManga(fetchCartoonList())
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val cartoons = fetchCartoonList()
        return SMangaUpdate(
            manga = { buildManga(cartoons) },
            // As on the website: featured cartoons first, then newest-first.
            chapters = {
                // Chronological numbering (oldest cartoon = chapter 1) so the app doesn't
                // invent arbitrary numbers when chapter names contain none.
                val numbers = cartoons.sortedBy { it.dateUpload }.withIndex()
                    .associate { (i, c) -> c.slug to i + 1 }
                cartoons
                    .sortedWith(
                        compareByDescending<CartoonDto> { it.featured }
                            .thenByDescending { it.dateUpload },
                    )
                    .map { it.toSChapter(baseUrl, numbers[it.slug] ?: 0) }
            },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val image = chapter.memo["image"]?.stringOrNull ?: return emptyList()
        val bonusImage = chapter.memo["bonus_image"]?.stringOrNull.orEmpty()
        val urls = buildList {
            add("$baseUrl/data/media/cartoons/$image")
            if (bonusImage.isNotEmpty()) add("$baseUrl/data/media/cartoons/bonus/$bonusImage")
        }
        return urls.mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/nichtlustig/"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/nichtlustig/${chapter.url}/"

    private suspend fun fetchCartoonList(): List<CartoonDto> {
        val list = client.get("$baseUrl/get_cartoons_list.php", jsonHeaders, Fetch.XHR)
            .parseAs<List<CartoonDto>>()
        return list.distinctBy { it.slug }
    }

    private fun buildManga(cartoons: List<CartoonDto>): SManga = SManga(url = ARCHIVE_URL, title = SERIES_TITLE).apply {
        thumbnailUrl = COVER_URL
        author = "Joscha Sauer"
        status = SManga.Status.ONGOING
        description = "Das komplette NICHTLUSTIG-Archiv von Joscha Sauer: Jeder Cartoon ist ein eigenes Kapitel, das Bonuspanel die zweite Seite."
        genres = cartoons.flatMap { it.tags.split(' ').filter { t -> t.isNotBlank() } }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(15).map { it.key }
    }

    companion object {
        private const val ARCHIVE_URL = "alle-cartoons"
        private const val SERIES_TITLE = "Nichtlustig"

        /** Local dummy URL; [CoverInterceptor] serves the bundled cover from APK assets. */
        private const val COVER_URL = "http://$COVER_HOST/nichtlustig/cover.jpg"
    }
}
