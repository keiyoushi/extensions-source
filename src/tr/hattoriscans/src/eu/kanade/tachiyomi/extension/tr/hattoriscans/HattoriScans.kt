package eu.kanade.tachiyomi.extension.tr.hattoriscans

import android.util.Base64
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.DEFAULT_CACHE_CONTROL
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.nio.ByteBuffer
import java.text.Collator
import java.util.Locale
import kotlin.experimental.xor
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@Source
abstract class HattoriScans : KeiSource() {
    override val altTitlesHeading = "Alternatif isimler"

    override val supportsFilterFetching = true

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(2)
        addInterceptor(::resignExpiredPage)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/latest", Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("""article:has(a[href^="/manga/"])""").map { card ->
            SManga(
                url = card.selectFirst("h3 > a")!!.absUrl("href").toHttpUrl().pathSegments[1],
                title = card.selectFirst("h3")!!.text(),
                thumbnailUrl = card.selectFirst("img[src]")?.absUrl("src"),
            )
        }
        return MangasPage(mangas, false)
    }

    // The site's list API has no filtering or paging; one request at its limit of 50
    // holds the whole catalogue, filtered locally.
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = coroutineScope {
        val listDeferred = async { client.get("$baseUrl/api/manga?limit=$LIST_LIMIT", Fetch.XHR).parseAs<List<MangaListItemDto>>() }
        val matchedIds = query.trim().takeIf { it.isNotBlank() }?.let { q ->
            val url = "$baseUrl/api/manga/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", q)
                .build()
            client.get(url, Fetch.XHR).parseAs<List<SearchItemDto>>().mapTo(HashSet()) { it.id }
        }

        val type = filters.firstInstanceOrNull<TypeFilter>()?.selected.orEmpty()
        val status = filters.firstInstanceOrNull<StatusFilter>()?.selected.orEmpty()
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.selected.orEmpty()
        val genreMode = filters.firstInstanceOrNull<GenreModeFilter>()?.selected ?: "all"
        val sort = filters.firstInstanceOrNull<SortFilter>()?.selected ?: "rating"

        val mangas = listDeferred.await()
            .asSequence()
            .filter { matchedIds == null || it.id in matchedIds }
            .filter { type.isEmpty() || it.type == type }
            .filter { status.isEmpty() || it.status == status }
            .filter { manga ->
                if (genres.isEmpty()) return@filter true
                val names = manga.genres.map { it.name }
                if (genreMode == "any") genres.any { it in names } else genres.all { it in names }
            }
            .toList()
            .let { list ->
                when (sort) {
                    "rating" -> list.sortedByDescending { it.bayesianRating }
                    "oldest" -> list.sortedBy { it.createdAt }
                    "az" -> list.sortedWith(compareBy(TURKISH_COLLATOR) { it.title })
                    "za" -> list.sortedWith(compareByDescending(TURKISH_COLLATOR) { it.title })
                    else -> list.sortedByDescending { it.createdAt }
                }
            }
            .map { it.toSManga(baseUrl) }

        MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.getOrNull(0) != "manga") {
            return null
        }
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        return client.get("$baseUrl/api/manga/$slug", Fetch.XHR).parseAs<MangaDetailsDto>().toSManga(baseUrl)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/manga/${chapter.memo.getString("manga")}/${chapter.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                client.get("$baseUrl/api/manga/${manga.url}", Fetch.XHR).parseAs<MangaDetailsDto>().toSManga(baseUrl)
            } else {
                manga
            }
        },
        chapters = {
            if (fetchChapters) {
                client.get("$baseUrl/api/manga/${manga.url}/chapters", Fetch.XHR).parseAs<ChapterListDto>()
                    .chapters.map { it.toSChapter(manga.url) }
            } else {
                chapters
            }
        },
    )

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        return client.get(chapterUrl, Fetch.DOCUMENT).chapterImages().mapIndexed { index, url ->
            Page(index, imageUrl = url.newBuilder().fragment(chapterUrl).build().toString())
        }
    }

    private fun Response.chapterImages(): List<HttpUrl> {
        val chapter = extractNextJs<ChapterPagesDto>() ?: throw Exception("pages data not found")

        return decryptPages(chapter.payload, chapter.version, chapter.id)
            .map { baseUrl.toHttpUrl().resolve(it)!! }
    }

    private fun decryptPages(cipher: String, version: Int, chapterId: String): List<String> {
        val key = "$SALT:$version:$chapterId".sha256()
        val data = Base64.decode(cipher, Base64.URL_SAFE or Base64.NO_WRAP)

        val salt = data.copyOfRange(0, 8)
        val encrypted = data.copyOfRange(16, data.size)

        val block = key + salt + ByteArray(4)
        val counter = ByteBuffer.wrap(block)
        val decrypted = ByteArray(encrypted.size)

        for (offset in encrypted.indices step 32) {
            counter.putInt(block.size - 4, offset / 32)
            val stream = block.sha256()

            for (i in 0 until minOf(32, encrypted.size - offset)) {
                decrypted[offset + i] = encrypted[offset + i] xor stream[i]
            }
        }

        return decrypted.decodeToString().parseAs()
    }

    // Page links are signed for a few hours; the fragment holds the chapter url
    private fun resignExpiredPage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val chapterUrl = request.url.fragment ?: return chain.proceed(request)
        val response = chain.proceed(request)
        if (response.code != 403) return response
        response.close()

        val path = request.url.encodedPath
        val url = resignedPages(chapterUrl).firstOrNull { it.encodedPath == path }
            ?: throw IOException("Page not found in $chapterUrl")
        return chain.proceed(request.newBuilder().url(url).build())
    }

    // Last re-signed chapter, so its other expired pages need no further request
    private var resigned: ResignedPages? = null

    @Synchronized
    private fun resignedPages(chapterUrl: String): List<HttpUrl> {
        val now = Clock.System.now()
        resigned?.let { if (it.chapterUrl == chapterUrl && now - it.fetchedAt < RESIGNED_TTL) return it.urls }
        val urls = try {
            val response = client.newCall(
                Request.Builder()
                    .url(chapterUrl)
                    .headers(headers)
                    .cacheControl(DEFAULT_CACHE_CONTROL)
                    .fetch(Fetch.DOCUMENT)
                    .build(),
            ).execute()
            if (!response.isSuccessful) {
                response.close()
                throw IOException("HTTP error ${response.code}")
            }
            response.chapterImages()
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e)
        }
        resigned = ResignedPages(chapterUrl, now, urls)
        return urls
    }

    private class ResignedPages(val chapterUrl: String, val fetchedAt: Instant, val urls: List<HttpUrl>)

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/api/genres", Fetch.XHR).parseAs()

    override fun getFilterList(data: JsonElement?) = FilterList(
        buildList {
            add(SortFilter())
            add(TypeFilter())
            add(StatusFilter())
            data?.parseAs<List<GenreDto>>()?.let { genres ->
                add(GenreModeFilter())
                add(GenreFilter(genres.map { it.name }))
            }
        },
    )

    companion object {
        private const val LIST_LIMIT = 50
        private val RESIGNED_TTL = 1.hours
        private val TURKISH_COLLATOR = Collator.getInstance(Locale.forLanguageTag("tr"))
        private const val SALT = "hs_anti_scrape_v1_2026_salt_default"
    }
}
