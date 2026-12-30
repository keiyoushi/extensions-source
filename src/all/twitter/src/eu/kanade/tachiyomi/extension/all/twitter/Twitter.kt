package eu.kanade.tachiyomi.extension.all.twitter

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.GraphQLErrorInterceptor
import keiyoushi.utils.firstInstance
import keiyoushi.utils.graphQLGet
import keiyoushi.utils.parseGraphQLAs
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

@Source
abstract class Twitter : KeiSource() {
    private val apiUrl = "https://api.x.com/graphql"
    private val apiHeaders: Headers
        get() {
            val cookies = client.cookieJar.loadForRequest(baseUrl.toHttpUrl()).associate { it.name to it.value }
            val csrfToken = cookies["ct0"]
            if (csrfToken == null || "auth_token" !in cookies) throw IOException("Log in via WebView.")
            return headersBuilder()
                .set("Authorization", "Bearer $BEARER_TOKEN")
                .set("x-csrf-token", csrfToken)
                .build()
        }

    private val seenUsers = mutableSetOf<String>()
    private var nextCursor: String? = null

    override val supportsLatest = false

    // only 50 searches per 15 minutes for each account are possible +
    // account might get suspended if rate limit is hit multiple times
    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(GraphQLErrorInterceptor())
        rateLimit(40, 15.minutes) { it.encodedPath.endsWith("/SearchByRawQuery") }
        callTimeout(Duration.ZERO)
    }

    // uses "For you" page, repeats itself after a while
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        if (page == 1) {
            nextCursor = null
            seenUsers.clear()
        }
        val timeline = client.graphQLGet(
            "$apiUrl/u6gNT28_o4QnTUuNDtg0ow/HomeTimeline",
            apiHeaders,
            variables = HomeVariables(
                count = 20,
                cursor = nextCursor,
            ),
            fetch = Fetch.XHR,
        ).parseGraphQLAs<HomeResponse>().home.timeline

        nextCursor = timeline.cursor
        val mangas = timeline.users.map { it.toSManga() }.distinctBy { it.url }
        return MangasPage(mangas, seenUsers.addAll(mangas.map { it.url }))
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (page == 1) {
            nextCursor = null
            seenUsers.clear()
        }
        val product = filters.firstInstance<SearchFilter>().value
        val timeline = client.graphQLGet(
            "$apiUrl/WZB0Wu6rk1me5i7dClnTDw/SearchByRawQuery",
            apiHeaders,
            variables = SearchVariables(
                rawQuery = if (product == "People") query else "$query filter:images",
                product = product,
                count = 50,
                cursor = nextCursor,
            ),
            fetch = Fetch.XHR,
        ).parseGraphQLAs<SearchResponse>().search.searchTimeline.timeline!!

        nextCursor = timeline.cursor
        val mangas = timeline.users.map { it.toSManga() }.distinctBy { it.url }
        // A few active accounts can fill every page, so stop once there are no new ones to not waste the rate limit
        val hasNewUsers = seenUsers.addAll(mangas.map { it.url })
        return MangasPage(mangas, hasNewUsers && timeline.items.size >= MIN_PAGE_SIZE)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(SearchFilter())

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.").removePrefix("mobile.") !in listOf(baseUrl.toHttpUrl().host, "twitter.com")) return null
        val segments = url.pathSegments
        if (segments[0] == "i") {
            if (segments.size < 3 || segments[1] != "user") return null
            return getMangaUpdate(SManga(url = segments[2], title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
        }

        return client.graphQLGet(
            "$apiUrl/ck5KkZ8t5cOmoLssopN99Q/UserByScreenName",
            apiHeaders,
            variables = ScreenNameVariables(segments[0]),
            fetch = Fetch.XHR,
        ).parseGraphQLAs<UserResponse<User>>().user?.result?.toSManga()?.apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/i/user/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (!fetchDetails) return@SMangaUpdate manga
            val user = client.graphQLGet(
                "$apiUrl/8r5oa_2vD0WkhIAOkY4TTA/UserByRestId",
                apiHeaders,
                variables = UserVariables(manga.url),
                fetch = Fetch.XHR,
            ).parseGraphQLAs<UserResponse<User>>().user?.result
            user?.toSManga() ?: throw IOException("This account doesn't exist or is suspended.")
        },
        chapters = {
            if (!fetchChapters) return@SMangaUpdate chapters
            val stored = chapters.map { it.url }.toSet()
            val posts = mutableListOf<Tweet>()
            var cursor: String? = null
            do {
                val timeline = client.graphQLGet(
                    "$apiUrl/jCRhbOzdgOHp6u9H4g2tEg/UserMedia",
                    apiHeaders,
                    variables = MediaVariables(
                        userId = manga.url,
                        count = 100,
                        includePromotedContent = false,
                        cursor = cursor,
                    ),
                    fetch = Fetch.XHR,
                ).parseGraphQLAs<UserResponse<UserMedia>>().user?.result?.timeline?.timeline ?: break
                val tweets = timeline.tweets
                posts += tweets
                cursor = timeline.cursor
            } while (tweets.isNotEmpty() && tweets.none { it.id in stored })

            (posts.mapNotNull { it.toSChapter() } + chapters)
                .distinctBy { it.url }
                .sortedByDescending { it.url.toLong() }
        },
    )

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/i/status/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.graphQLGet(
        "$apiUrl/qxWQxcMLiTPcavz9Qy5hwQ/TweetResultByRestId",
        apiHeaders,
        variables = TweetVariables(
            tweetId = chapter.url,
            includePromotedContent = false,
            withCommunity = false,
            withVoice = false,
        ),
        fetch = Fetch.XHR,
    ).parseGraphQLAs<TweetResponse>().tweetResult.tweet?.photos.orEmpty()
        .mapIndexed { index, photo ->
            Page(index, imageUrl = "${photo.url}?name=orig")
        }

    companion object {
        // The web client's own token, the same for everyone
        private const val BEARER_TOKEN = "AAAAAAAAAAAAAAAAAAAAANRILgAAAAAAnNwIzUejRCOuH5E6I8xnZz4puTs%3D1Zv7ttfk8LF81IUq16cHjhLTvJu4FA33AGWWjCpTnA"
        private const val MIN_PAGE_SIZE = 20
    }
}
