package eu.kanade.tachiyomi.extension.th.comicgo

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.minutes

@Source
abstract class ComicGo :
    KeiSource(),
    ConfigurableSource {

    override fun OkHttpClient.Builder.configureClient() = apply {
        // The site allows 60 page lists a minute
        rateLimit(55, 1.minutes) { it.encodedPath.endsWith("/pages") }
        addInterceptor(SignedImageInterceptor(::getImageUrls))
    }

    private val preferences by getPreferencesLazy()

    private val apiUrl get() = "$baseUrl/api/v1"

    override suspend fun getPopularMangaList(page: Int) = getMangaList(page) { addQueryParameter("sort", "popular") }

    override suspend fun getLatestMangaList(page: Int) = getMangaList(page) { addQueryParameter("sort", "latest") }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangaList(page) {
        addQueryParameter("q", query)
        filters.filterIsInstance<UrlFilter>().forEach { it.addTo(this) }
        addTaxa(filters.filterIsInstance<TaxonFilter>())
    }

    private suspend fun getMangaList(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$apiUrl/search".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", "60")
            .apply(parameters)
            .build()
        val result = client.get(url, Fetch.XHR).parseAs<SearchPage>()
        return MangasPage(result.hits.map { it.comic.toSManga() }, page < result.totalPages)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val comicSlug = when (url.pathSegments[0]) {
            "comic" -> slug
            "read" -> getChapterPage(slug).comic.slug
            else -> return null
        }
        return getComicPage(comicSlug).comic.toSManga().apply { initialized = true }
    }

    private suspend fun getComicPage(slug: String) = client.get("$apiUrl/comics/$slug", Fetch.XHR).parseAs<ComicPage>()

    override fun getMangaUrl(manga: SManga) = "$baseUrl/comic/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val comicPage = getComicPage(manga.url)
        return SMangaUpdate(
            manga = { comicPage.comic.toSManga() },
            chapters = { if (fetchChapters) getChapterList(manga.url, comicPage.chapters) else chapters },
        )
    }

    private suspend fun getChapterList(slug: String, firstPage: ChapterList): List<SChapter> = coroutineScope {
        val nextPages = (2..firstPage.totalPages).map { page ->
            async { client.get("$apiUrl/comics/$slug/chapters?order=desc&page=$page", Fetch.XHR).parseAs<ChapterList>() }
        }.awaitAll()

        val isMember = isLoggedIn
        val hideLocked = !isMember && preferences.getBoolean(PREF_HIDE_LOCKED, true)
        (listOf(firstPage) + nextPages).flatMap { it.items }
            .filterNot { hideLocked && it.access.gated }
            .map { it.toSChapter(isMember) }
    }

    private val isLoggedIn get() = client.cookieJar.loadForRequest(baseUrl.toHttpUrl()).any { it.name == LOGIN_COOKIE }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = getComicPage(manga.url).related.map { it.toSManga() }

    private suspend fun getChapterPage(slug: String) = client.get("$apiUrl/chapters/$slug", Fetch.XHR).parseAs<ChapterPage>()

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/read/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter) = getImageUrls(chapter.url).mapIndexed { index, url ->
        Page(index, imageUrl = "$url#${chapter.url}/$index")
    }

    private suspend fun getImageUrls(chapterSlug: String): List<HttpUrl> {
        val response = try {
            client.get("$apiUrl/chapters/$chapterSlug/pages", Fetch.XHR)
        } catch (e: HttpException) {
            if (e.code == 401) error("ตอนนี้สำหรับสมาชิก กรุณาเข้าสู่ระบบผ่าน WebView (สมัครฟรี)")
            throw e
        }

        val siteUrl = baseUrl.toHttpUrl()
        return response.parseAs<PageList>().pages.map { siteUrl.resolve(it.src)!! }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get("$apiUrl/taxa", Fetch.XHR).parseAs<TaxonList>().items.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val taxa = data?.parseAs<List<Taxon>>().orEmpty().groupBy { it.kind }
        return FilterList(
            buildList {
                add(SortFilter())
                add(StatusFilter())
                add(TypeFilter())
                add(MinChaptersFilter())
                add(MinRatingFilter())
                add(SelfTranslatedFilter())
                add(AdultFilter())
                if (taxa.isNotEmpty()) add(TaxaMatchFilter())
                taxa.forEach { (kind, options) -> add(TaxonFilter(TAXON_KINDS[kind] ?: kind, options)) }
            },
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_HIDE_LOCKED
            title = "ซ่อนตอนที่ยังไม่ปลดล็อก"
            summary = "ตอนใหม่บางตอนเปิดให้สมาชิกอ่านก่อน 24 ชม. เข้าสู่ระบบผ่าน WebView (สมัครฟรี) เพื่ออ่านได้ทันที"
            setDefaultValue(true)
        }.also(screen::addPreference)
    }
}

private const val LOGIN_COOKIE = "cl_li"
private const val PREF_HIDE_LOCKED = "hide_locked"
