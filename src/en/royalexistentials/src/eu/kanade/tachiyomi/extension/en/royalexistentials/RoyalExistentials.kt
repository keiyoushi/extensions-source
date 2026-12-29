package eu.kanade.tachiyomi.extension.en.royalexistentials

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
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup

@Source
abstract class RoyalExistentials : KeiSource() {

    override val supportsLatest = false

    override fun getHomeUrl(): String = "$baseUrl/archive"

    private val apiUrl: String
        get() = "$baseUrl/api/read/json"

    private fun mainManga(): SManga = SManga(
        url = MANGA_PATH,
        title = "Royal Existentials",
        author = "Aarthi Parthasarathy",
        artist = "Chaitanya Krishnan",
        description = DESCRIPTION,
        genres = listOf("Webcomic", "Satire", "History", "Social Commentary", "Feminism"),
        status = SManga.Status.ON_HIATUS,
        thumbnailUrl = AVATAR_URL,
    )

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(
        mangas = listOf(mainManga()),
        hasNextPage = false,
    )

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val trimmed = query.trim()
        val matches = trimmed.isEmpty() ||
            "royal existentials".contains(trimmed, ignoreCase = true) ||
            "falana".contains(trimmed, ignoreCase = true) ||
            "aarthi".contains(trimmed, ignoreCase = true) ||
            "chaitanya".contains(trimmed, ignoreCase = true)
        return MangasPage(
            mangas = if (matches) listOf(mainManga()) else emptyList(),
            hasNextPage = false,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val path = url.encodedPath
        return if (path.startsWith("/post/") || path == "/" || path == MANGA_PATH) {
            mainManga()
        } else {
            null
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { mainManga() },
        chapters = { if (fetchChapters) fetchAllChapters() else chapters },
    )

    private suspend fun fetchAllChapters(): List<SChapter> {
        val posts = mutableListOf<TumblrPostDto>()
        var start = 0
        var total = Int.MAX_VALUE

        while (start < total) {
            val url = apiUrl.toHttpUrl().newBuilder()
                .addQueryParameter("num", PAGE_SIZE.toString())
                .addQueryParameter("start", start.toString())
                .build()
                .toString()

            val response = fetchTumblrJson(url)
            total = response.postsTotal
            if (response.posts.isEmpty()) break

            posts.addAll(response.posts)
            start += response.posts.size
        }

        return posts
            .filter { it.type == "photo" && it.pageUrls().isNotEmpty() }
            .sortedWith(compareByDescending<TumblrPostDto> { parseIssueNumber(it) ?: -1 }.thenByDescending { it.unixTimestamp })
            .map { post ->
                val issueNumber = parseIssueNumber(post)
                val title = formatChapterName(post, issueNumber)
                SChapter(
                    url = post.id,
                    name = title,
                    number = issueNumber?.toDouble(),
                    dateUpload = post.unixTimestamp * 1000L,
                    thumbnail = post.bestThumbnailUrl()?.let { SChapter.Thumbnail(it) },
                )
            }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val postId = chapter.url.trimStart('/')
        val url = apiUrl.toHttpUrl().newBuilder()
            .addQueryParameter("id", postId)
            .build()
            .toString()

        val response = fetchTumblrJson(url)
        val post = response.posts.firstOrNull() ?: return emptyList()

        return post.pageUrls().mapIndexed { index, imageUrl ->
            Page(index = index, imageUrl = imageUrl)
        }
    }

    private suspend fun fetchTumblrJson(url: String): TumblrApiResponseDto {
        val raw = client.get(url, headers, Fetch.XHR).body.string()
        val json = raw
            .removePrefix(JSONP_PREFIX)
            .trim()
            .removeSuffix(";")
        return json.parseAs()
    }

    private fun parseIssueNumber(post: TumblrPostDto): Int? {
        val caption = post.photoCaption?.let { Jsoup.parseBodyFragment(it).wholeText() }.orEmpty()
        ISSUE_NUMBER_REGEX.find(caption)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        SLUG_ISSUE_REGEX.find(post.slug)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        return null
    }

    private fun formatChapterName(post: TumblrPostDto, issueNumber: Int?): String {
        val caption = post.photoCaption?.let { Jsoup.parseBodyFragment(it).wholeText() }.orEmpty()
        val rawTitle = if (issueNumber != null) {
            CAPTION_TITLE_REGEX.find(caption)?.groupValues?.get(1)
                ?.trim()
                ?.trimEnd('.', ',', ';', ':')
                ?.takeIf { it.isNotEmpty() }
                ?.take(MAX_TITLE_LENGTH)
        } else {
            null
        }

        val cleanedTitle = rawTitle?.let { title ->
            if (title.length >= MAX_TITLE_LENGTH) {
                title.substringBeforeLast(' ', title) + "…"
            } else {
                title
            }
        }

        return when {
            issueNumber != null && cleanedTitle != null -> "#$issueNumber - $cleanedTitle"
            issueNumber != null -> "#$issueNumber"
            else -> "Issue ${post.id}"
        }
    }

    companion object {
        private const val MANGA_PATH = "/archive"
        private const val PAGE_SIZE = 50
        private const val JSONP_PREFIX = "var tumblr_api_read = "
        private const val MAX_TITLE_LENGTH = 90
        private const val AVATAR_URL = "https://64.media.tumblr.com/avatar_e22c3ebb653f_512.pnj"

        private val ISSUE_NUMBER_REGEX = Regex("""#(\d+)""")
        private val SLUG_ISSUE_REGEX = Regex("""issue0*(\d+)""", RegexOption.IGNORE_CASE)
        private val CAPTION_TITLE_REGEX = Regex(
            """#\d+[\s,.:;-]+([^.!?]+(?:[.!?])?)""",
        )

        private const val DESCRIPTION =
            "Royal Existentials is a weekly webcomic series that uses Indian vintage art and imagery to tell stories of historical (and contemporary) angst. " +
                "Created by Falana Films, written and produced by Aarthi Parthasarathy, with layout and additional art by Chaitanya Krishnan.\n\n" +
                "Inspired by David Malki's Wondermark, the comic addresses social and feminist issues with a uniquely Indian viewpoint using public-domain Indian miniature paintings.\n\n" +
                "Originally updated every Friday (2014–2018)."
    }
}
