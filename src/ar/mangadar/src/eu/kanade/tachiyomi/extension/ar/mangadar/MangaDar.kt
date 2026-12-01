package eu.kanade.tachiyomi.extension.ar.mangadar

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.longOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class MangaDar : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2)

    private val apiUrl get() = "$baseUrl/wp-json/mangadar/v1"

    private suspend fun getMangaList(page: Int, configure: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$apiUrl/manga".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .apply(configure)
            .build()
        return client.get(url, Fetch.XHR).parseAs<ListResponse<MangaDto>>().toMangasPage()
    }

    // ============================== Popular ==============================

    override suspend fun getPopularManga(page: Int) = getMangaList(page) { addQueryParameter("sort", "popular") }

    // ============================== Latest ===============================

    override suspend fun getLatestUpdates(page: Int) = getMangaList(page) { addQueryParameter("sort", "updated") }

    // ============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangaList(page) {
        if (query.isNotBlank()) addQueryParameter("q", query.trim())
        filters.filterIsInstance<SelectFilter>().forEach { it.addTo(this) }
    }

    // ============================== Filters ==============================

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/terms", Fetch.XHR).parseAs()

    override fun getFilterList(data: JsonElement?): FilterList {
        val terms = data?.parseAs<TermsDto>() ?: return FilterList(SortFilter())
        return FilterList(
            SortFilter(),
            TermFilter("النوع", "type", terms.types),
            TermFilter("الحالة", "status", terms.statuses),
            TermFilter("التصنيف", "genres", terms.genres),
        )
    }

    // ============================== Details ==============================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.pathSegments.firstOrNull() != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getManga(slug).toSManga()
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getManga(manga.url).toSManga() else manga },
        chapters = {
            if (fetchChapters) {
                val id = manga.memo[MANGA_ID]?.longOrNull ?: getManga(manga.url).id
                client.get("$apiUrl/manga/$id/chapters", Fetch.XHR).parseAs<ListResponse<ChapterDto>>()
                    .items.filterNot { it.locked }.map { it.toSChapter() }
            } else {
                chapters
            }
        },
    )

    private suspend fun getManga(slug: String): MangaDto = client.get("$apiUrl/manga/slug/$slug", Fetch.XHR).parseAs()

    // ============================== Pages ===============================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val id = chapter.memo[CHAPTER_ID]?.longOrNull ?: throw Exception("Refresh chapter list")
        val pages = client.get("$apiUrl/chapter/$id", Fetch.XHR).parseAs<ChapterResponse>().chapter.pages
        return pages.mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }
    }

    // ============================== URLs ================================

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}/"

    override fun getChapterUrl(chapter: SChapter): String = baseUrl + chapter.url

    companion object {
        const val MANGA_ID = "mangaId"
        const val CHAPTER_ID = "chapterId"
    }
}
