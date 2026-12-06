package eu.kanade.tachiyomi.extension.zh.yemancomic

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class Yemancomic : KeiSource() {

    // The site serves a redirecting desktop page to non-mobile agents; a mobile UA is mandatory.
    override fun Headers.Builder.configureHeaders() = add("User-Agent", MOBILE_USER_AGENT)

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2)

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("comiclists/9")
            .addPathSegment(CATEGORY_ALL)
            .addPathSegment("3")
            .addPathSegment("$page.html")
            .build()
        return comiclist(url)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("update")
            .addPathSegment("$page.html")
            .build()
        return comiclist(url)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) return getPopularMangaList(page)
        if (page > 1) return MangasPage(emptyList(), false)
        val body = FormBody.Builder().add("key", query).build()
        val result = client.post("$baseUrl/api/front/index/search", headers, Fetch.XHR, body).parseAs<SearchResponse>()
        return MangasPage(result.data.mapNotNull { it.toSManga() }, false)
    }

    private suspend fun comiclist(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.parseMangaCards().map { it.toSManga() }
        return MangasPage(mangas, mangas.isNotEmpty())
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = document.parseMangaDetails(manga.url).toSManga(),
            chapters = document.parseChapters().map { it.toSChapter(manga.url) },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.parsePages()
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = url.bookId() ?: return null
        return getMangaUpdate(
            SManga.create().apply { this.url = id },
            emptyList(),
            fetchDetails = true,
            fetchChapters = false,
        ).manga()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/book/${manga.url}"

    companion object {
        private const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        private const val CATEGORY_ALL = "全部"
    }
}

private fun MangaCard.toSManga() = SManga.create().apply {
    url = id
    title = this@toSManga.title
    thumbnailUrl = this@toSManga.thumbnailUrl
}

private fun MangaDetails.toSManga() = SManga.create().apply {
    url = id
    title = this@toSManga.title
    status = this@toSManga.status
    genre = this@toSManga.genre
    description = this@toSManga.description
    thumbnailUrl = this@toSManga.thumbnailUrl
}

private fun ChapterData.toSChapter(mangaId: String) = SChapter.create().apply {
    url = "/chapter/$mangaId/${this@toSChapter.id}.html"
    name = this@toSChapter.name
}
