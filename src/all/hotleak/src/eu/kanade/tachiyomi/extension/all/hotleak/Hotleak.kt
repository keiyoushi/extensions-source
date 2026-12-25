package eu.kanade.tachiyomi.extension.all.hotleak

import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.get
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.jsonInstance
import keiyoushi.utils.obj
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class Hotleak :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val mediaHeaders: Headers
        get() = headersBuilder()
            .set("X-Requested-With", "XMLHttpRequest")
            .build()

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchCreators("$baseUrl/hot?page=$page")

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchLatest("$baseUrl/photos?page=$page")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/search".toHttpUrl().newBuilder()
            .addQueryParameter("search", query.trim())
            .addQueryParameter("page", page.toString())
            .build()
        return fetchCreators(url.toString())
    }

    private suspend fun fetchCreators(url: String): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("#content-wrapper article.movie-item > a[href]").mapNotNull { card ->
            val slug = card.creatorSlug() ?: return@mapNotNull null
            SManga(
                url = slug,
                title = card.selectFirst(".movie-name h3")?.text() ?: return@mapNotNull null,
                thumbnailUrl = card.selectFirst("img.post-thumbnail")?.absUrl("src"),
            )
        }
        return MangasPage(mangas, document.hasNextPage())
    }

    private suspend fun fetchLatest(url: String): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("#content-wrapper article.movie-item > a[href]")
            .mapNotNull { card ->
                val slug = card.creatorSlug() ?: return@mapNotNull null
                SManga(
                    url = slug,
                    title = "@$slug",
                    thumbnailUrl = card.selectFirst("img.post-thumbnail")?.absUrl("src"),
                )
            }
            .distinctBy { it.url }
        return MangasPage(mangas, document.hasNextPage())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (!url.isSite()) return null
        val slug = url.pathSegments.firstOrNull { it.isNotEmpty() }?.takeIf { it !in RESERVED_PATHS } ?: return null
        return fetchMangaDetails(slug)?.apply { initialized = true }
    }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        val segment = url.pathSegments.firstOrNull { it.isNotEmpty() }
        return when (segment) {
            null, "hot" -> getPopularMangaList(page)
            "photos" -> fetchLatest("$baseUrl/photos?page=$page")
            "videos" -> fetchLatest("$baseUrl/videos?page=$page")
            "creators" -> fetchCreators("$baseUrl/creators?page=$page")
            "search" -> fetchCreators(url.newBuilder().setQueryParameter("page", page.toString()).build().toString())
            else -> super.getMangasByUrl(url, page)
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchMangaDetails(manga.url) ?: manga else manga },
        chapters = { if (fetchChapters) fetchChapterList(manga.url, chapters) else chapters },
    )

    private suspend fun fetchMangaDetails(slug: String): SManga? {
        val document = client.get("$baseUrl/$slug", Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst("#media") == null) return null

        val title = document.selectFirst(".actor-name h1")?.text()?.takeIf { it.isNotBlank() } ?: return null
        val handle = document.selectFirst(".actor-movie span")?.text()?.takeIf { it.isNotBlank() }
        val counts = document.select("#myTab .nav-link").mapNotNull { tab ->
            val label = tab.text().substringBefore(" (").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val count = tab.text().substringAfter("(", "").substringBefore(")").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            label to count
        }
        return SManga(
            url = slug,
            title = title,
            author = handle?.removePrefix("@"),
            thumbnailUrl = document.selectFirst("img.model-thumbnail")?.absUrl("src"),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("meta[name=description]")?.attr("content"))
                .build(),
            extraInfo = listOf(SManga.ExtraInfo("Handle", handle)) + counts.map { (label, count) -> SManga.ExtraInfo(label, count) },
            contentRating = SManga.ContentRating.Adults,
        )
    }

    private suspend fun fetchChapterList(slug: String, known: List<SChapter>): List<SChapter> {
        val pagesPref = preferences.getString(PAGES_PREF, PAGES_DEFAULT)
        val maxPages = pagesPref?.takeIf { it != PAGES_ALL }?.toIntOrNull() ?: Int.MAX_VALUE
        val includeVideos = preferences.getBoolean(INCLUDE_VIDEOS_PREF, false)
        val knownChapters = if (includeVideos) known else known.filterNot { it.isVideoPost }
        val knownUrls = knownChapters.mapTo(HashSet()) { it.url }
        // Chapters remember how deep the list was loaded and whether videos were included, so a
        // refresh that already covers the configured depth can stop at the first known post
        // instead of walking the whole feed.
        val deepest = knownChapters.maxByOrNull { it.memo[MEMO_DEPTH]?.stringOrNull?.toIntOrNull() ?: 0 }
        val knownDepth = deepest?.memo[MEMO_DEPTH]?.stringOrNull?.toIntOrNull() ?: 0
        val depthMatches = (deepest?.memo[MEMO_VIDEOS]?.stringOrNull == "1") == includeVideos
        val stopAtKnown = depthMatches && knownDepth >= maxPages

        val fetched = mutableListOf<MediaDto>()
        var pagesFetched = 0
        var complete = false
        while (pagesFetched < maxPages) {
            val items = fetchMediaPage(slug, pagesFetched + 1)
            pagesFetched++
            fetched += items.filter { includeVideos || !it.isVideo }
            if (items.size < MEDIA_PAGE_SIZE) {
                complete = true
                break
            }
            if (stopAtKnown && items.any { it.id.toString() in knownUrls }) break
        }

        val depth = when {
            complete -> Int.MAX_VALUE
            stopAtKnown -> knownDepth
            else -> pagesFetched
        }
        val chapters = fetched.map { it.toSChapter(slug, depth, includeVideos) }
        return (chapters + knownChapters)
            .distinctBy { it.url }
            .sortedByDescending { it.dateUpload }
    }

    private suspend fun fetchMediaPage(slug: String, page: Int): List<MediaDto> {
        val url = "$baseUrl/$slug".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("type", "all")
            .addQueryParameter("order", "0")
            .build()
        return client.get(url, mediaHeaders, Fetch.XHR).parseAs()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val creator = chapter.memo[MEMO_CREATOR]?.stringOrNull ?: return emptyList()
        val kind = chapter.memo[MEMO_KIND]?.stringOrNull ?: return emptyList()
        val lowRes = preferences.getBoolean(LOW_RES_PREF, false)
        val image = when {
            lowRes -> chapter.memo[MEMO_THUMB]?.stringOrNull
            else -> chapter.memo[MEMO_IMAGE]?.stringOrNull
        } ?: fetchEntryImage(creator, kind, chapter.url, lowRes) ?: return emptyList()
        return listOf(Page(0, imageUrl = image))
    }

    private suspend fun fetchEntryImage(creator: String, kind: String, id: String, thumbnail: Boolean): String? {
        val document = client.get("$baseUrl/$creator/$kind/$id", Fetch.DOCUMENT).asJsoup()
        val item = document.selectFirst(".light-gallery-item[data-title=$id]") ?: return null
        if (thumbnail) return item.attr("data-thumb").ifBlank { null }
        item.attr("data-src").takeIf { it.isNotBlank() }?.let { return it }
        val video = item.attr("data-video").takeIf { it.isNotBlank() } ?: return null
        return jsonInstance.parseToJsonElement(video)["attributes"]?.obj?.getStringOrNull("poster")
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String {
        val creator = chapter.memo[MEMO_CREATOR]?.stringOrNull ?: return baseUrl
        val kind = chapter.memo[MEMO_KIND]?.stringOrNull ?: return baseUrl
        return "$baseUrl/$creator/$kind/${chapter.url}"
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = PAGES_PREF
            title = "Maximum posts to load"
            summary = "Fetching more posts costs more time and network traffic.\nCurrently: %s"
            entries = arrayOf("All posts") + Array(PAGES_MAX) { "${it + 1} ${if (it == 0) "page" else "pages"} (${(it + 1) * MEDIA_PAGE_SIZE} posts)" }
            entryValues = arrayOf(PAGES_ALL) + Array(PAGES_MAX) { (it + 1).toString() }
            setDefaultValue(PAGES_DEFAULT)
        }.let(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = INCLUDE_VIDEOS_PREF
            title = "Include video posts"
            summary = "List video posts as chapters. Their page shows the poster; open the chapter in WebView to watch the video."
            setDefaultValue(false)
        }.let(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = LOW_RES_PREF
            title = "Use low resolution images"
            summary = "Load thumbnails instead of full-size images to save data."
            setDefaultValue(false)
        }.let(screen::addPreference)
    }

    private fun HttpUrl.isSite(): Boolean = host.removePrefix("www.") == baseUrl.toHttpUrl().host.removePrefix("www.")

    private fun Element.creatorSlug(): String? = absUrl("href").toHttpUrlOrNull()
        ?.pathSegments
        ?.firstOrNull { it.isNotEmpty() }
        ?.takeIf { it !in RESERVED_PATHS }

    private fun Document.hasNextPage(): Boolean = selectFirst("#pagination a[rel=next]") != null

    companion object {
        private const val MEDIA_PAGE_SIZE = 48

        private const val PAGES_PREF = "posts_pages"
        private const val PAGES_ALL = "all"
        private const val PAGES_DEFAULT = PAGES_ALL
        private const val PAGES_MAX = 50

        private const val INCLUDE_VIDEOS_PREF = "include_videos"
        private const val LOW_RES_PREF = "low_res_images"

        private val RESERVED_PATHS = setOf("hot", "photos", "videos", "creators", "search", "usc2257")
    }
}
