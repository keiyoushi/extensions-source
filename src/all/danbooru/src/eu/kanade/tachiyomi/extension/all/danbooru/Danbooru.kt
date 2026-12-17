package eu.kanade.tachiyomi.extension.all.danbooru

import android.content.SharedPreferences
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class Danbooru :
    KeiSource(),
    ConfigurableSource {

    override val linksHeading = "Source"

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(4) { it.host == baseUrl.toHttpUrl().host }
        .rateLimit(30, 15.seconds) { it.encodedPath.startsWith("/original/") }

    private val preference by getPreferencesLazy()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(filterOrder("created_at")))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = if (filters.firstInstanceOrNull<FilterType>()?.isArtists == true) {
        searchArtists(page, query, filters.firstInstanceOrNull<FilterOrder>()?.selected)
    } else {
        searchPools(page, query, filters)
    }

    private suspend fun searchPools(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/pools/gallery".toHttpUrl().newBuilder()

        url.setEncodedQueryParameter("search[category]", "series")

        filters.forEach {
            when (it) {
                is FilterTags -> if (it.state.isNotBlank()) {
                    url.addQueryParameter("search[post_tags_match]", it.state)
                }
                is FilterDescription -> if (it.state.isNotBlank()) {
                    url.addQueryParameter("search[description_matches]", it.state)
                }
                is FilterIsDeleted -> if (it.state) {
                    url.addEncodedQueryParameter("search[is_deleted]", "true")
                }
                is FilterCategory -> {
                    url.setEncodedQueryParameter("search[category]", it.selected)
                }
                is FilterOrder -> if (it.selected != null) {
                    url.addEncodedQueryParameter("search[order]", it.selected)
                }
                else -> {}
            }
        }

        url.addEncodedQueryParameter("page", page.toString())

        if (query.isNotBlank()) {
            url.addQueryParameter("search[name_contains]", query)
        }

        val document = client.get(url.build(), Fetch.DOCUMENT).asJsoup()

        val entries = document.select("article.post-preview").map {
            searchMangaFromElement(it)
        }
        val hasNextPage = document.selectFirst("a.paginator-next") != null

        return MangasPage(entries, hasNextPage)
    }

    private suspend fun searchArtists(page: Int, query: String, order: String?): MangasPage {
        val url = "$baseUrl/artists.json".toHttpUrl().newBuilder()
            .addQueryParameter("search[is_deleted]", "false")
            .addQueryParameter("only", "id,name")
            .addQueryParameter("limit", ARTIST_LIMIT.toString())
            .addQueryParameter("page", page.toString())

        if (order != null) {
            url.addQueryParameter("search[order]", order)
        }
        if (query.isNotBlank()) {
            url.addQueryParameter("search[any_name_matches]", "*${query.trim()}*")
        }

        val artists = client.get(url.build(), Fetch.XHR).parseAs<List<Artist>>()

        return MangasPage(artists.map { it.toSManga() }, artists.size == ARTIST_LIMIT)
    }

    private fun searchMangaFromElement(element: Element) = SManga(
        url = element.selectFirst(".post-preview-link")!!.absUrl("href").toHttpUrl().encodedPath,
        title = element.selectFirst("div.text-center")!!.text(),
        thumbnailUrl = element.previewUrl(),
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val type = url.pathSegments[0]
        val id = url.pathSegments.getOrNull(1)?.toIntOrNull()
        val tags = url.queryParameter("tags")

        val manga = when {
            id != null && type in ENTRY_PATHS -> SManga(url = "/$type/$id", title = "")
            type == "posts" && !tags.isNullOrEmpty() -> findArtist(tags)
            else -> null
        } ?: return null

        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga().apply {
            initialized = true
        }
    }

    // A posts search for an artist's tag is that artist's page
    private suspend fun findArtist(tag: String): SManga? {
        val url = "$baseUrl/artists.json".toHttpUrl().newBuilder()
            .addQueryParameter("search[name]", tag)
            .addQueryParameter("only", "id,name")
            .build()

        return client.get(url, Fetch.XHR).parseAs<List<Artist>>().firstOrNull()?.toSManga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) mangaDetails(manga) else manga },
        chapters = { if (fetchChapters) chapterList(manga) else chapters },
    )

    private suspend fun mangaDetails(manga: SManga): SManga {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        return manga.apply {
            when (type) {
                "pools" -> poolDetails(document)
                "artists" -> artistDetails(document)
                else -> postDetails(document)
            }
        }
    }

    private fun SManga.poolDetails(document: Document) {
        title = document.selectFirst(".pool-category-series, .pool-category-collection")?.text()
            ?: document.selectFirst("h1")!!.text()
        description = MarkdownDescription.Builder()
            .description(document.getElementById("description"))
            .build()
        author = document.selectFirst("#description a[href*=artists]")?.ownText()
        artist = author
        updateStrategy = if (preference.splitChaptersPref) UpdateStrategy.ALWAYS_UPDATE else UpdateStrategy.ONLY_FETCH_ONCE
    }

    private fun SManga.artistDetails(document: Document) {
        title = document.selectFirst("#a-show a.heading")!!.text()
        author = title
        artist = title
        description = MarkdownDescription.Builder()
            .description(document.selectFirst(".artist-wiki"))
            .links(document.select("h6:containsOwn(URLs) + ul a:last-child:not(.inactive-artist-url)").map { it.text() to it.absUrl("href") })
            .build()
        altTitles = document.select("a.artist-other-name:not([href*=group_name])").map { it.text() }
        extraInfo = listOf(SManga.ExtraInfo("Group", document.selectFirst("strong:containsOwn(Group) ~ a")?.text()))
        thumbnailUrl = document.selectFirst("article.post-preview")?.previewUrl()
    }

    private fun SManga.postDetails(document: Document) {
        val source = document.selectFirst("#post-info-source a")

        title = document.title().removeSuffix(" | Danbooru")
        author = document.select("ul.artist-tag-list a.search-tag").joinToString { it.text() }.ifEmpty { null }
        artist = author
        genres = document.select("#tag-list ul:not(.artist-tag-list) a.search-tag").map { it.text() }
        val ageRating = document.selectFirst("#post-info-rating")?.ownText()?.substringAfter(": ")
        description = MarkdownDescription.Builder()
            .field("Rating", ageRating)
            .build()
        contentRating = when (ageRating) {
            "General" -> SManga.ContentRating.Everyone
            "Sensitive" -> SManga.ContentRating.Teen
            "Questionable" -> SManga.ContentRating.Mature
            "Explicit" -> SManga.ContentRating.Adults
            else -> null
        }
        externalLinks = listOfNotNull(source?.let { SManga.ExternalLink(it.text(), it.absUrl("href")) })
        thumbnailUrl = document.selectFirst("meta[property=og:image]")?.attr("content")
        updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
    }

    private suspend fun chapterList(manga: SManga): List<SChapter> = if (manga.type == "pools") {
        poolChapters(manga)
    } else {
        postChapters(postSearch(getMangaUrl(manga)))
    }

    private suspend fun poolChapters(manga: SManga): List<SChapter> {
        val pool = client.get(jsonUrl(manga.url).build(), Fetch.XHR).parseAs<Pool>()

        if (!preference.splitChaptersPref) {
            return listOf(SChapter(url = manga.url, name = "Oneshot", dateUpload = Instant.tryParse(pool.updatedAt)))
        }

        return pool.postIds.mapIndexed { index, id ->
            SChapter(url = "/posts/$id", name = "Post ${index + 1}")
        }.reversed().apply {
            firstOrNull()?.dateUpload = Instant.tryParse(pool.updatedAt)
        }
    }

    // Posts the site hides from anonymous users come without any file
    private suspend fun postChapters(tags: String): List<SChapter> = fetchPosts(tags, "id,created_at,file_url")
        .filter { it.fileUrl != null }
        .map { SChapter(url = "/posts/${it.id}", name = "Post #${it.id}", dateUpload = Instant.tryParse(it.createdAt)) }

    override suspend fun getPageList(chapter: SChapter): List<Page> = fetchPosts(postSearch(getChapterUrl(chapter)), "id,media_asset[variants]").mapNotNull { it.imageUrl }.mapIndexed { index, imageUrl ->
        Page(index, imageUrl = imageUrl)
    }

    // The posts an entry or chapter stands for, as a tag search
    private suspend fun postSearch(url: String): String {
        val (type, id) = url.toHttpUrl().pathSegments
        return when (type) {
            "pools" -> "ordpool:$id"
            "artists" -> client.get(jsonUrl("/artists/$id").addQueryParameter("only", "id,name").build(), Fetch.XHR).parseAs<Artist>().name
            else -> "id:$id"
        }
    }

    // Every post of a search, in the site's order
    private suspend fun fetchPosts(tags: String, fields: String): List<Post> = buildList {
        var page = 1
        do {
            val url = "$baseUrl/posts.json".toHttpUrl().newBuilder()
                .addQueryParameter("tags", tags)
                .addQueryParameter("limit", POST_LIMIT.toString())
                .addQueryParameter("page", (page++).toString())
                .addQueryParameter("only", fields)
                .build()
            val batch = client.get(url, Fetch.XHR).parseAs<List<Post>>()
            addAll(batch)
        } while (batch.size == POST_LIMIT)
    }

    private fun jsonUrl(path: String) = "$baseUrl$path.json".toHttpUrl().newBuilder()

    private val SManga.type: String get() = getMangaUrl(this).toHttpUrl().pathSegments[0]

    override fun getFilterList(data: JsonElement?) = FilterList(
        FilterType(),
        FilterOrder(),
        Filter.Separator(),
        Filter.Header("Pools only"),
        FilterDescription(),
        FilterTags(),
        FilterIsDeleted(),
        FilterCategory(),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = CHAPTER_LIST_PREF
            title = "Split posts into individual chapters"
            summary = "Each post of a pool becomes its own chapter"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    // Largest size in the preview's srcset
    private fun Element.previewUrl(): String? = selectFirst("source")?.attr("srcset")
        ?.substringAfterLast(',')?.trim()
        ?.substringBeforeLast(' ')

    private val SharedPreferences.splitChaptersPref: Boolean
        get() = getBoolean(CHAPTER_LIST_PREF, false)
}

private const val CHAPTER_LIST_PREF = "prefChapterList"
private const val ARTIST_LIMIT = 50
private const val POST_LIMIT = 200
private val ENTRY_PATHS = setOf("pools", "artists", "posts")
