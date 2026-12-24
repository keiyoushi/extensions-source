package eu.kanade.tachiyomi.extension.ar.eshadow

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class Eshadow : KeiSource() {

    override val supportsLatest = false

    private suspend fun getMangas(query: String = "") = "$baseUrl/api/manga".toHttpUrl().newBuilder()
        .addQueryParameter("q", query)
        .build()
        .let { client.get(it, Fetch.XHR).parseAs<MangaList>().toMangasPage(baseUrl) }

    override suspend fun getPopularMangaList(page: Int) = getMangas()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangas(query)

    override suspend fun getLatestMangaList(page: Int) = throw UnsupportedOperationException()

    private fun getSlug(manga: SManga) = manga.memo["slug"]!!.string.let { OLD_SLUGS[it] ?: it }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${getSlug(manga)}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/read/${chapter.memo["slug"]?.string ?: chapter.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        // By slug: the ids of entries saved from eshadow.net aren't known to the new site.
        val details = client.get("$baseUrl/api/manga/${getSlug(manga)}", Fetch.XHR).parseAs<MangaDetails>().manga

        return SMangaUpdate(details.toSManga(baseUrl), details.toSChapterList())
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // Chapters saved from eshadow.net carry their page links, still online there.
        val images = chapter.memo["pages"]?.parseAs<List<String>>()
            ?: client.get("$baseUrl/api/chapters/${chapter.url}", Fetch.XHR).parseAs<ChapterDetails>().chapter.pages.map { baseUrl + it }

        return images.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    companion object {
        /** Slugs of eshadow.net that shadowss.net changed. */
        private val OLD_SLUGS = mapOf(
            "manga" to "boruto-two-blue-vortex",
            "boruto-two-blue-vortex-english" to "boruto-two-blue-vortex",
        )
    }
}
