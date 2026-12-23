package eu.kanade.tachiyomi.extension.all.onlyhaven

import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class OnlyHaven :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val apiUrl get() = "$baseUrl/api/v1"

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchCreators(page, sort = "bookmarked")

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchCreators(page, sort = "updated")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = fetchCreators(
        page = page,
        query = query.trim(),
        service = filters.firstInstanceOrNull<ServiceFilter>()?.value,
        gender = filters.firstInstanceOrNull<GenderFilter>()?.value,
        sort = filters.firstInstanceOrNull<SortFilter>()?.value,
        content = filters.firstInstanceOrNull<ContentFilter>()?.value,
        tag = filters.firstInstanceOrNull<TagFilter>()?.state?.trim()?.takeIf { it.isNotEmpty() },
    )

    private suspend fun fetchCreators(
        page: Int,
        query: String = "",
        sort: String? = null,
        service: String? = null,
        gender: String? = null,
        content: String? = null,
        tag: String? = null,
    ): MangasPage {
        val offset = (page - 1) * FEED_LIMIT
        val url = "$apiUrl/creators".toHttpUrl().newBuilder()
            .addQueryParameter("o", offset.toString())
            .addQueryParameter("n", FEED_LIMIT.toString())
            .apply {
                query.takeIf { it.isNotEmpty() }?.let { addQueryParameter("q", it) }
                sort?.let { addQueryParameter("sort", it) }
                service?.let { addQueryParameter("service", it) }
                gender?.let { addQueryParameter("gender", it) }
                content?.let { addQueryParameter("content", it) }
                tag?.let { addQueryParameter("tag", it) }
            }
            .build()

        val response = client.get(url, Fetch.XHR).parseAs<CreatorsPage>()
        return MangasPage(
            mangas = response.creators.map { it.toSManga() },
            hasNextPage = offset + response.creators.size < response.total,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val segments = url.pathSegments.filter { it.isNotEmpty() }
        val creators = segments.indexOf("creators")
        if (creators < 0) return null

        val service = segments.getOrNull(creators + 1)?.takeIf { it in SERVICE_VALUES } ?: return null
        val id = segments.getOrNull(creators + 2) ?: return null
        return fetchProfile(service, id)?.toSManga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val service = manga.memo[MEMO_SERVICE]?.stringOrNull ?: return SMangaUpdate(manga, chapters)

        return SMangaUpdate(
            manga = {
                if (fetchDetails) fetchProfile(service, manga.url)?.toSManga() ?: manga else manga
            },
            chapters = {
                if (fetchChapters) fetchPostChapters(service, manga.url) else chapters
            },
        )
    }

    private suspend fun fetchProfile(service: String, id: String): CreatorProfile? = client.get("$apiUrl/$service/user/$id/profile", Fetch.XHR, ensureSuccess = false).use { response ->
        when {
            response.isSuccessful -> response.parseAs<CreatorProfile>()
            response.code == 404 -> null
            else -> throw HttpException(response.code)
        }
    }

    private suspend fun fetchPostChapters(service: String, creatorId: String): List<SChapter> {
        val maxPages = preferences.getString(PAGES_PREF, PAGES_DEFAULT)?.toIntOrNull() ?: Int.MAX_VALUE
        val hidePostsWithoutImages = preferences.getBoolean(HIDE_NO_IMAGE_PREF, true)
        val chapters = mutableListOf<SChapter>()

        for (page in 0 until maxPages) {
            val url = "$apiUrl/$service/user/$creatorId/posts".toHttpUrl().newBuilder()
                .addQueryParameter("o", (page * FEED_LIMIT).toString())
                .addQueryParameter("n", FEED_LIMIT.toString())
                .addQueryParameter("compact", "1")
                .build()

            val posts = client.get(url, Fetch.XHR).parseAs<CreatorPostsPage>().posts
            chapters += posts
                .filter { !hidePostsWithoutImages || it.hasImageAttachments() }
                .map { it.toSChapter(service, creatorId) }
            if (posts.size < FEED_LIMIT) break
        }

        // Unique numbers stop "Skip duplicate chapters" merging posts
        chapters.forEachIndexed { index, chapter -> chapter.chapterNumber = (chapters.size - index).toFloat() }
        return chapters
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val service = chapter.memo[MEMO_SERVICE]?.stringOrNull ?: return emptyList()
        val creatorId = chapter.memo[MEMO_CREATOR]?.stringOrNull ?: return emptyList()

        val post = client.get("$apiUrl/$service/user/$creatorId/post/${chapter.url}", Fetch.XHR).parseAs<PostDetail>()
        return post.toImageUrls().mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }
    }

    override fun getMangaUrl(manga: SManga): String {
        val service = manga.memo[MEMO_SERVICE]?.stringOrNull ?: return baseUrl
        return "$baseUrl/creators/$service/${manga.url}"
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val service = chapter.memo[MEMO_SERVICE]?.stringOrNull ?: return baseUrl
        val creatorId = chapter.memo[MEMO_CREATOR]?.stringOrNull ?: return baseUrl
        return "$baseUrl/creators/$service/$creatorId/post/${chapter.url}"
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        ServiceFilter(),
        GenderFilter(),
        SortFilter(),
        ContentFilter(),
        TagFilter(),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = PAGES_PREF
            title = "Posts to load"
            summary = "Each page is up to $FEED_LIMIT posts. Loading more pages costs more time and network traffic.\nCurrently: %s"
            entries = Array(PAGES_MAX) { "${it + 1} ${if (it == 0) "page" else "pages"} (${(it + 1) * FEED_LIMIT} posts)" } + "All"
            entryValues = Array(PAGES_MAX) { (it + 1).toString() } + PAGES_ALL
            setDefaultValue(PAGES_DEFAULT)
        }.let(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_NO_IMAGE_PREF
            title = "Hide posts without images"
            summary = "Leave out posts whose attachments contain no image, since they open with no pages."
            setDefaultValue(true)
        }.let(screen::addPreference)
    }

    companion object {
        private const val FEED_LIMIT = 50

        private const val PAGES_PREF = "posts_pages"
        private const val PAGES_ALL = "all"
        private const val PAGES_DEFAULT = "25"
        private const val PAGES_MAX = 25

        private const val HIDE_NO_IMAGE_PREF = "hide_posts_without_images"
    }
}
