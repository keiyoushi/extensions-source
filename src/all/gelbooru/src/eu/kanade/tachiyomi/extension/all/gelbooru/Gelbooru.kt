package eu.kanade.tachiyomi.extension.all.gelbooru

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Gelbooru : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3) { it.host == baseUrl.toHttpUrl().host && it.encodedPath == "/index.php" }

    override suspend fun getPopularMangaList(page: Int) = searchPosts(page, SORT_SCORE)

    override suspend fun getLatestMangaList(page: Int) = searchPosts(page, "")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (filters.firstInstanceOrNull<TypeFilter>()?.isArtists == true) {
            return if (query.isBlank()) featuredArtists() else searchArtists(page, "*${query.trim().replace(' ', '_')}*")
        }
        val filterTags = filters.filterIsInstance<TagFilter>().mapNotNull { it.tag }
        return searchPosts(page, (listOf(query.trim()) + filterTags).joinToString(" "))
    }

    private suspend fun searchPosts(page: Int, tags: String): MangasPage {
        val document = getPostList(page, tags)
        val mangas = document.select(POST_SELECTOR).map { post ->
            val id = post.postId()
            val image = post.selectFirst("img")
            SManga(
                url = "$POST/$id",
                title = "Post $id",
                thumbnailUrl = image?.absUrl("src"),
                // The tags come escaped twice
                genres = image?.attrOrNull("title")?.let { Parser.unescapeEntities(it, false) }?.split(' ')
                    ?.filterNot { it.isEmpty() || it.startsWith("score:") || it.startsWith("rating:") }
                    ?.map { it.replace('_', ' ') }
                    .orEmpty(),
            )
        }
        return MangasPage(mangas, document.hasNextPostPage(page))
    }

    private suspend fun getPostList(page: Int, tags: String): Document {
        val url = siteUrl("post", "list")
            .addQueryParameter("tags", "$tags $EXCLUDED_TAGS".trim())
            .addQueryParameter("pid", ((page - 1) * POSTS_PER_PAGE).toString())
            .build()
        return client.get(url, Fetch.DOCUMENT).asJsoup()
    }

    private suspend fun featuredArtists(): MangasPage {
        val document = client.get(siteUrl("extras", "artists").build(), Fetch.DOCUMENT).asJsoup()
        val artists = document.select("li:has(> a[href*=tags=])").map { row ->
            row.selectFirst("a")!!.toArtist().apply {
                thumbnailUrl = row.nextElementSibling()?.selectFirst("img")?.absUrl("src")
            }
        }
        return MangasPage(artists, hasNextPage = false)
    }

    // Sorted by type, artists come before every other tag
    private suspend fun searchArtists(page: Int, name: String): MangasPage {
        val url = siteUrl("tags", "list")
            .addQueryParameter("tags", name)
            .addQueryParameter("sort", "asc")
            .addQueryParameter("order_by", "type")
            .addQueryParameter("pid", ((page - 1) * TAGS_PER_PAGE).toString())
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val tags = document.select("table [class^=tag-type]")
        val artists = tags.filter { it.hasClass("tag-type-artist") }
        return MangasPage(artists.map { it.selectFirst("a")!!.toArtist() }, artists.size == tags.size && document.hasNextPage())
    }

    private fun Element.toArtist() = SManga(
        url = "$ARTIST/${absUrl("href").toHttpUrl().queryParameter("tags")!!}",
        title = text().replace('_', ' '),
    )

    override fun getFilterList(data: JsonElement?) = FilterList(
        TypeFilter(),
        Filter.Separator(),
        Filter.Header("Posts are searched by tag: blue_eyes -hat"),
        SortFilter(),
        RatingFilter(),
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.queryParameter("page") != "post") return null
        val manga = when (url.queryParameter("s")) {
            // The search leaves out videos and hidden posts, which the post page still serves
            "view" -> url.queryParameter("id")?.let { searchPosts(1, "id:$it") }
            "list" -> url.queryParameter("tags")?.takeUnless { ' ' in it.trim() }?.let { searchArtists(1, it) }
            else -> null
        }?.mangas?.singleOrNull() ?: return null
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga) = entryUrl(manga.url)

    override fun getChapterUrl(chapter: SChapter) = entryUrl(chapter.url)

    private fun entryUrl(entry: String): String {
        val key = entry.substringAfter('/')
        val url = if (entry.startsWith("$ARTIST/")) {
            siteUrl("post", "list").addQueryParameter("tags", key)
        } else {
            siteUrl("post", "view").addQueryParameter("id", key)
        }
        return url.build().toString()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = if (manga.url.startsWith("$ARTIST/")) {
        getArtist(manga, chapters, fetchChapters)
    } else {
        getPost(manga)
    }

    private suspend fun getArtist(manga: SManga, chapters: List<SChapter>, fetchChapters: Boolean): SMangaUpdate {
        val tag = manga.url.substringAfter('/')
        val firstPage = getPostList(1, tag)
        manga.apply {
            artist = title
            author = title
            thumbnailUrl = firstPage.selectFirst("$POST_SELECTOR img")?.absUrl("src")
        }
        return SMangaUpdate(manga) { if (fetchChapters) getArtistPosts(tag, firstPage) else chapters }
    }

    private suspend fun getArtistPosts(tag: String, firstPage: Document): List<SChapter> = buildList {
        var page = 1
        var document = firstPage
        while (true) {
            document.select(POST_SELECTOR).mapTo(this) { post ->
                val id = post.postId()
                SChapter(url = "$POST/$id", name = "Post #$id", number = null)
            }
            if (!document.hasNextPostPage(page)) break
            document = getPostList(++page, tag)
        }
    }

    private suspend fun getPost(manga: SManga): SMangaUpdate {
        val document = getPostPage(getMangaUrl(manga))
        val info = document.select("#tag-list > li:not([class])")
        val rating = info.valueOf("Rating")
        val artists = document.select("#tag-list > .tag-type-artist > a").joinToString { it.text() }.ifEmpty { null }

        val details = SManga(
            url = manga.url,
            title = manga.title,
            artist = artists,
            author = artists,
            genres = document.select("#tag-list > [class^=tag-type]:not(.tag-type-artist) > a").map { it.text() },
            thumbnailUrl = document.selectFirst("#image")?.absUrl("src"),
            contentRating = when (rating) {
                "General" -> SManga.ContentRating.Everyone
                "Sensitive" -> SManga.ContentRating.Teen
                "Questionable" -> SManga.ContentRating.Mature
                "Explicit" -> SManga.ContentRating.Adults
                else -> null
            },
            stats = SManga.Stats(likes = document.selectFirst("[id^=psc]")?.text()?.toLongOrNull()),
            externalLinks = listOf(SManga.ExternalLink("Source", info.labelled("Source")?.selectFirst("a")?.absUrl("href"))),
            extraInfo = listOf(
                SManga.ExtraInfo("Rating", rating),
                SManga.ExtraInfo("Character", document.select("#tag-list > .tag-type-character > a").map { it.text() }),
                SManga.ExtraInfo("Copyright", document.select("#tag-list > .tag-type-copyright > a").map { it.text() }),
                SManga.ExtraInfo("Source", info.valueOf("Source")),
                SManga.ExtraInfo("Size", info.valueOf("Size")),
                SManga.ExtraInfo("Uploader", document.selectFirst("#tag-list a[href*=s=profile]")?.text()),
            ),
            status = SManga.Status.COMPLETED,
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
        )
        val chapter = SChapter(
            url = manga.url,
            name = "Post",
            number = null,
            dateUpload = DATE_FORMAT.tryParseDateTime(info.valueOf("Posted"), SITE_ZONE),
        )
        return SMangaUpdate(details, listOf(chapter))
    }

    private fun List<Element>.labelled(label: String) = firstOrNull { it.ownText().startsWith("$label:") }

    // Text between the label and the first element, blank when a link follows
    private fun List<Element>.valueOf(label: String) = labelled(label)
        ?.textNodes()?.first()?.text()?.substringAfter(':')?.trim()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val image = getPostPage(getChapterUrl(chapter)).selectFirst("a:containsOwn(Original image)")!!
        return listOf(Page(0, imageUrl = image.absUrl("href")))
    }

    // A deleted post redirects to the post list
    private suspend fun getPostPage(url: String): Document {
        val response = client.get(url, Fetch.DOCUMENT)
        if (response.request.url.queryParameter("s") != "view") {
            response.close()
            throw Exception("This post was removed from the site, migrate or remove it")
        }
        return response.asJsoup()
    }

    private fun Element.postId() = selectFirst("a")!!.absUrl("href").toHttpUrl().queryParameter("id")!!

    private fun Document.hasNextPostPage(page: Int) = hasNextPage() && page * POSTS_PER_PAGE <= MAX_OFFSET

    // The site's next arrow is missing on the page before the last
    private fun Document.hasNextPage() = selectFirst(".pagination b + a, #paginator b + a") != null

    private fun siteUrl(page: String, section: String) = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment("index.php")
        .addQueryParameter("page", page)
        .addQueryParameter("s", section)
}

private const val POST = "post"
private const val ARTIST = "artist"
private const val POST_SELECTOR = "article.thumbnail-preview"
private const val POSTS_PER_PAGE = 42
private const val TAGS_PER_PAGE = 50

// Deepest offset the site serves
private const val MAX_OFFSET = 20_000

// Videos, and the posts the site leaves out by default
private const val EXCLUDED_TAGS = "-video -loli -shota"

private val SITE_ZONE = ZoneId.of("America/Chicago")
private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
