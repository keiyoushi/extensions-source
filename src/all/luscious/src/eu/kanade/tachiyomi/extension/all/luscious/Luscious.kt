package eu.kanade.tachiyomi.extension.all.luscious

import android.content.SharedPreferences
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.graphQLBody
import keiyoushi.utils.graphQLGet
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseGraphQLAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import kotlin.time.Duration.Companion.minutes

@Source
abstract class Luscious :
    KeiSource(),
    ConfigurableSource {

    private val lusLang: String get() = toLusLang(lang)

    private val preferences: SharedPreferences by getPreferencesLazy {
        // "position" of older versions, which the API no longer accepts (HTTP 400)
        if (contains(orderPrefKey) && getString(orderPrefKey, null) !in ORDER_VALUES) edit().remove(orderPrefKey).apply()
        // switch of older versions
        if (contains("PER_PICTURE_$lang")) edit().remove("PER_PICTURE_$lang").apply()
    }

    private val orderPrefKey get() = "SORT_$lang"

    private val apiBaseUrl: String get() = "$baseUrl/graphql/nobatch/"
    private val cdnHost get() = "ah-img." + baseUrl.toHttpUrl().topPrivateDomain()

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(videoGifInterceptor)
        .addNetworkInterceptor(rewriteOctetStream)
        .rateLimit(60, 1.minutes) { it.pathSegments.firstOrNull() in API_PATHS }

    // a video's gif is at .gif or .jpg, else the still frame passed in the fragment
    private val videoGifInterceptor = Interceptor { chain ->
        val request = chain.request()
        val url = request.url
        val name = url.pathSegments.last()
        if (url.host != cdnHost || !name.endsWith(".gif")) return@Interceptor chain.proceed(request)

        val alternatives = listOfNotNull(
            url.newBuilder().setPathSegment(url.pathSize - 1, name.removeSuffix(".gif") + ".jpg").build(),
            url.fragment?.toHttpUrl(),
        )
        var response = chain.proceed(request)
        for (alternative in alternatives) {
            if (response.code != 404) break
            response.close()
            response = chain.proceed(request.newBuilder().url(alternative).build())
        }
        response
    }

    private val rewriteOctetStream: Interceptor = Interceptor { chain ->
        val originalResponse: Response = chain.proceed(chain.request())
        if (originalResponse.header("Content-Type") == "application/octet-stream" && originalResponse.request.url.encodedPath.endsWith(".webp")) {
            val orgBody = originalResponse.body.source()
            val newBody = orgBody.asResponseBody("image/webp".toMediaType())
            originalResponse.newBuilder()
                .body(newBody)
                .build()
        } else {
            originalResponse
        }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getAlbumList(page, getSortFilters(POPULAR_DEFAULT_SORT_STATE, lusLang))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getAlbumList(page, getSortFilters(LATEST_DEFAULT_SORT_STATE, lusLang))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getAlbumList(page, filters, query)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain()) return null
        if (url.pathSegments.getOrNull(0) != "albums") return null
        val id = url.pathSegments.getOrNull(1)?.substringAfterLast("_")?.toLongOrNull()?.toString() ?: return null
        val album = getAlbum(id)

        return detailsParse(album.album.get, album.picture.list.info.totalItems).apply { initialized = true }
    }

    private fun buildAlbumListRequestInput(page: Int, filters: FilterList, query: String = ""): Variables {
        val sortByFilter = filters.firstInstance<SortBySelectFilter>()
        val albumTypeFilter = filters.firstInstance<AlbumTypeSelectFilter>()
        val selectionFilter = filters.firstInstance<SelectionSelectFilter>()
        val interestsFilter = filters.firstInstance<InterestGroupFilter>()
        val languagesFilter = filters.firstInstance<LanguageGroupFilter>()
        val tagsFilter = filters.firstInstance<TagTextFilters>()
        val creatorFilter = filters.firstInstance<CreatorTextFilters>()
        val favoriteFilter = filters.firstInstance<FavoriteTextFilters>()
        val genreFilter = filters.firstInstance<GenreGroupFilter>()
        val contentTypeFilter = filters.firstInstance<ContentTypeSelectFilter>()
        val albumSizeFilter = filters.firstInstance<AlbumSizeSelectFilter>()
        val restrictGenresFilter = filters.firstInstance<RestrictGenresSelectFilter>()
        return Variables(
            Input(
                display = sortByFilter.selected,
                page = page,
                filters = mutableListOf<Filter>().apply {
                    if (contentTypeFilter.selected != FILTER_VALUE_IGNORE) {
                        add(contentTypeFilter.toJsonObject("content_id"))
                    }

                    if (albumTypeFilter.selected != FILTER_VALUE_IGNORE) {
                        add(albumTypeFilter.toJsonObject("album_type"))
                    }

                    if (selectionFilter.selected != FILTER_VALUE_IGNORE) {
                        add(selectionFilter.toJsonObject("selection"))
                    }

                    if (albumSizeFilter.selected != FILTER_VALUE_IGNORE) {
                        add(albumSizeFilter.toJsonObject("picture_count_rank"))
                    }

                    if (restrictGenresFilter.selected != FILTER_VALUE_IGNORE) {
                        add(restrictGenresFilter.toJsonObject("restrict_genres"))
                    }

                    with(interestsFilter) {
                        if (this.selected.isEmpty()) {
                            throw Exception("Please select an Interest")
                        }
                        add(this.toJsonObject("audience_ids"))
                    }

                    val languageIds = listOfNotNull(lusLang.takeIf { it != FILTER_VALUE_IGNORE }) + languagesFilter.selected
                    if (languageIds.isNotEmpty()) {
                        add(Filter(name = "language_ids", value = languageIds.joinToString("") { "+$it" }))
                    }

                    if (tagsFilter.state.isNotEmpty()) {
                        val tags = "+${tagsFilter.state.lowercase()}".replace(" ", "_")
                            .replace("_,", "+").replace(",_", "+").replace(",", "+")
                            .replace("+-", "-").replace("-_", "-").trim()
                        add(
                            Filter(
                                name = "tagged",
                                value = tags,
                            ),
                        )
                    }

                    if (creatorFilter.state.isNotEmpty()) {
                        add(
                            Filter(
                                name = "created_by_id",
                                value = creatorFilter.state,
                            ),
                        )
                    }

                    if (favoriteFilter.state.isNotEmpty()) {
                        add(
                            Filter(
                                name = "favorite_by_user_id",
                                value = favoriteFilter.state,
                            ),
                        )
                    }

                    if (genreFilter.anyNotIgnored()) {
                        add(genreFilter.toJsonObject("genre_ids"))
                    }

                    if (query != "") {
                        add(
                            Filter(
                                name = "search_query",
                                value = query,
                            ),
                        )
                    }
                },
            ),
        )
    }

    private suspend fun getAlbumList(page: Int, filters: FilterList, query: String = ""): MangasPage {
        val input = buildAlbumListRequestInput(page, filters, query)
        val data = client.graphQLGet(
            apiBaseUrl,
            query = ALBUM_LIST_REQUEST_GQL,
            operationName = "AlbumList",
            variables = input.toJsonElement(),
            fetch = Fetch.XHR,
        ).parseGraphQLAs<AlbumListData>()
        with(data.album.list) {
            return MangasPage(
                this.items.map { SManga(url = it.url, title = it.title, thumbnailUrl = it.cover.url) },
                this.info.hasNextPage,
            )
        }
    }

    private fun albumId(url: String) = baseUrl.toHttpUrl().resolve(url)!!.pathSegments[1].substringAfterLast("_")

    // the album and how many of its pictures the site lists
    private suspend fun getAlbum(id: String): AlbumGetData = client.graphQLGet(
        apiBaseUrl,
        query = albumInfoQuery,
        operationName = "AlbumGet",
        variables = AlbumGetVariables(id, pictureListInput(id, 1)).toJsonElement(),
        fetch = Fetch.XHR,
    ).parseGraphQLAs<AlbumGetData>()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val id = albumId(manga.url)
        val album = getAlbum(id)
        val listed = album.picture.list.info.totalItems

        val chapterList = if (fetchChapters) {
            getPictures(id, listed).mapIndexed { i, picture ->
                SChapter(
                    url = picture.url!!,
                    name = listOfNotNull(i + 1, picture.title?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" - "),
                    chapterNumber = (i + 1).toFloat(),
                    dateUpload = (picture.created?.toLong() ?: 0L) * 1000L,
                )
            }.reversed()
        } else {
            chapters
        }

        return SMangaUpdate(detailsParse(album.album.get, listed).apply { url = manga.url }, chapterList)
    }

    private fun detailsParse(data: FullAlbum, listed: Int): SManga {
        val genres = listOfNotNull(data.language?.title) +
            data.labels +
            data.genres.map { it.title } +
            data.audiences.map { it.title } +
            data.tags.map { it.text } +
            data.content.title
        val artist = data.tags.find { it.text.contains("Artist:") }?.text?.substringAfter(":")?.trim()
        return SManga(
            url = data.url,
            title = data.title,
            artist = artist,
            author = artist,
            description = MarkdownDescription.Builder()
                .description(if (listed < data.numberOfPictures) "Log in via WebView to list all ${data.numberOfPictures} pictures" else null)
                .description(data.description)
                .field("Pictures", data.numberOfPictures.toString())
                .field("Animated Pictures", data.numberOfAnimatedPictures.toString())
                .build(),
            genre = genres.joinToString(),
            thumbnailUrl = data.cover.url,
        )
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val id = albumId(manga.url)
        val data = client.graphQLGet(
            apiBaseUrl,
            query = albumListRelatedQuery,
            operationName = "AlbumListRelated",
            variables = SingleIdVariable(id).toJsonElement(),
            fetch = Fetch.XHR,
        ).parseGraphQLAs<AlbumRelatedData>()
        with(data.album.listRelated) {
            return listOfNotNull(
                moreLikeThis,
                itemsLikedLikeThis,
                itemsCreatedByThisUser,
            ).flatMap { relatedItems ->
                relatedItems.map { SManga(url = it.url, title = it.title, thumbnailUrl = it.cover.url) }
            }
        }
    }

    // the album's pictures in the order setting's order
    private suspend fun getPictures(id: String, listed: Int): List<Picture> {
        val first = getPicturePages(id, 1..maxOf(pageCount(listed), 1))
        // pages past the album's count, which can be an hour old
        val rest = getPicturePages(id, first.size + 1..pageCount(first.first().info.totalItems))
        return (first + rest).flatMap { it.items }
    }

    private fun pageCount(pictures: Int) = (pictures + PICTURES_PER_PAGE - 1) / PICTURES_PER_PAGE

    private fun pictureListInput(id: String, page: Int) = Input(
        display = preferences.getString(orderPrefKey, ORDER_VALUES[0]),
        page = page,
        itemsPerPage = PICTURES_PER_PAGE,
        filters = listOf(Filter(name = "album_id", value = id)),
    )

    // pages of the album's picture list, several per request
    private suspend fun getPicturePages(id: String, pages: IntRange): List<PictureList> = coroutineScope {
        pages.chunked(PAGES_PER_REQUEST).map { batch ->
            async {
                val query = buildString {
                    append("query AlbumListOwnPictures(")
                    append(batch.indices.joinToString { "\$p$it: PictureListInput!" })
                    append(") { picture { ")
                    batch.indices.forEach { append("p$it: list(input: \$p$it) { info { total_items } items { title url created } } ") }
                    append("} }")
                }
                val variables = batch.withIndex().associate { (i, page) -> "p$i" to pictureListInput(id, page) }
                val body = graphQLBody(query, "AlbumListOwnPictures", variables)
                val lists = client.post(apiBaseUrl, Fetch.XHR, body).parseGraphQLAs<PictureListsData>().picture
                batch.indices.map { lists.getValue("p$it") }
            }
        }.awaitAll().flatten()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // album parts of older versions
        if (!chapter.url.startsWith("/pictures/")) throw Exception("Refresh the chapter list")

        val segments = baseUrl.toHttpUrl().resolve(chapter.url)!!.pathSegments
        val pictureId = segments[segments.indexOf("id") + 1]
        val url = "$baseUrl/api/v1/picture/get".toHttpUrl().newBuilder()
            .addQueryParameter("id", pictureId)
            .build()
        val response = client.get(url, Fetch.XHR.from(getChapterUrl(chapter)), ensureSuccess = false)
        if (response.code == 404) throw Exception(response.parseAs<ApiError>().error)
        val picture = response.parseAs<Picture>()
        return listOf(Page(0, imageUrl = getPictureUrl(picture)))
    }

    private fun getPictureUrl(picture: Picture): String = when {
        // gif of a video, unsigned on the image host
        picture.urlToVideo != null -> {
            val video = picture.urlToVideo.resolved()
            val still = picture.thumbnails.largest()?.url?.resolved()
            video.newBuilder()
                .host(cdnHost)
                .query(null)
                .setPathSegment(video.pathSize - 1, video.pathSegments.last().removeSuffix(".mp4") + ".gif")
                .fragment(still?.toString())
                .build()
        }

        picture.urlToOriginal != null -> {
            picture.urlToOriginal.resolved()
        }

        else -> {
            picture.thumbnails.largest()!!.url.resolved()
        }
    }.toString()

    private fun List<Cover>.largest(): Cover? = maxByOrNull { it.height * it.width }

    private fun String.resolved(): HttpUrl = "https://$cdnHost/".toHttpUrl().resolve(this)!!

    override fun getFilterList(data: JsonElement?): FilterList = getSortFilters(POPULAR_DEFAULT_SORT_STATE, lusLang)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = orderPrefKey
            title = "Picture order"
            entries = arrayOf("Oldest first", "Newest first", "Top rated")
            entryValues = ORDER_VALUES
            setDefaultValue(ORDER_VALUES[0])
            summary = "%s"
        }.also(screen::addPreference)
    }

    companion object {
        private val ORDER_VALUES = arrayOf("date_oldest", "date_newest", "rating_all_time")
        private val API_PATHS = setOf("graphql", "api")
    }
}
