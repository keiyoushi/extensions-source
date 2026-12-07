package eu.kanade.tachiyomi.multisrc.aesir

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.decodeHex
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

abstract class Aesir : KeiSource() {

    protected abstract val apiUrl: String

    protected abstract val cdnUrl: String

    protected open val siteHosts get() = setOf(baseUrl.toHttpUrl().host)

    override val supportsFilterFetching = true

    override fun OkHttpClient.Builder.configureClient() = rateLimit(4)
        .addInterceptor(ScrambleInterceptor())

    override suspend fun getPopularMangaList(page: Int) = getComicList(comicsUrl(page).addQueryParameter("sort", "popular").build())

    override suspend fun getLatestMangaList(page: Int) = getComicList(comicsUrl(page).addQueryParameter("sort", "latest").build())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = comicsUrl(page).apply {
            query.trim().ifEmpty { null }?.let { addQueryParameter("search", it) }
            filters.filterIsInstance<QueryFilter>().forEach { filter ->
                filter.value?.let { addQueryParameter(filter.param, it) }
            }
        }.build()
        return getComicList(url)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host !in siteHosts || url.pathSegments.getOrNull(0) != "comic") return null
        val slug = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        val manga = SManga.create().apply { this.url = "/comic/$slug" }
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val comic = client.get("$apiUrl/comics/${manga.url.substringAfterLast('/')}", Fetch.XHR)
            .parseAs<ResponseDto<ComicDto>>()
            .data
        return SMangaUpdate(comic.toSManga(cdnUrl), comic.chapters.map { it.toSChapter(chapterUrl(comic.slug, it)) })
    }

    protected open fun chapterUrl(comicSlug: String, chapter: ChapterDto) = "/comic/$comicSlug/chapter/${chapter.id}"

    protected open fun chapterId(chapter: SChapter) = chapter.url.substringAfterLast('/')

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterId = chapterId(chapter)
        val chapterUrl = getChapterUrl(chapter)
        val fetch = Fetch.XHR.from(chapterUrl)
        val challenge = client.get("$baseUrl/api/reader/challenge", fetch)
            .parseAs<ResponseDto<ChallengeDto>>()
            .data
        val manifestBody = ManifestRequestDto(chapterId, challenge.challenge, challenge.solve()).toJsonRequestBody()
        // The manifest also sets the aesir_media_sess cookie that /api/reader/media requires
        val dto = client.post("$baseUrl/api/reader/manifest", fetch, manifestBody)
            .parseAs<ResponseDto<ReaderDto>>()
            .data
        if (dto.locked) return emptyList()

        return dto.pages.sortedBy(PageDto::order).mapIndexed { index, page ->
            val imageUrl = "$baseUrl/api/reader/media".toHttpUrl().newBuilder()
                .addQueryParameter("token", page.token)
                .fragment(page.scrambleSeed?.let { decryptSeed(it, dto.readerTicket, chapterId) })
                .build()
            Page(index, chapterUrl, imageUrl.toString())
        }
    }

    // Cloudflare blocks /api/reader/media unless the Referer is the chapter's reader page
    override fun getImageRequest(page: Page): Request = Request.Builder()
        .url(page.imageUrl!!)
        .headers(headers)
        .fetch(Fetch.IMAGE.from(page.url))
        .build()

    // Scramble seed: hex "iv.ciphertext.tag", AES-GCM keyed on the reader ticket and the chapter id
    private fun decryptSeed(seed: String, ticket: String, chapterId: String): String {
        val (iv, ciphertext, tag) = seed.split('.').map(String::decodeHex)
        return (ciphertext + tag).aesDecrypt(aesGcm("$ticket:$chapterId".sha256(), iv)).decodeToString()
    }

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/genres", Fetch.XHR)
        .parseAs<ResponseDto<List<GenreDto>>>()
        .data
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs<List<GenreDto>>())

    private fun comicsUrl(page: Int) = "$apiUrl/comics".toHttpUrl().newBuilder()
        .addQueryParameter("page", page.toString())
        .addQueryParameter("limit", "24")

    private suspend fun getComicList(url: HttpUrl): MangasPage {
        val dto = client.get(url, Fetch.XHR).parseAs<ResponseDto<ComicListDto>>().data
        return MangasPage(dto.data.map { it.toSManga(cdnUrl) }, dto.hasNextPage)
    }
}
