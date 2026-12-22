package eu.kanade.tachiyomi.extension.all.luscious

import android.content.SharedPreferences
import android.os.Build
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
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
import keiyoushi.utils.languageTag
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
import java.io.IOException
import kotlin.time.Duration.Companion.minutes

@Source
abstract class Luscious :
    KeiSource(),
    ConfigurableSource {

    private val lusLang: String get() = toLusLang(lang)

    private val preferences: SharedPreferences by getPreferencesLazy {
        // "position" of older versions, which the API no longer accepts (HTTP 400)
        if (contains(orderPrefKey) && getString(orderPrefKey, null) !in ORDER_VALUES) edit().remove(orderPrefKey).apply()
    }

    private val orderPrefKey get() = "SORT_$lang"
    private val perPicturePrefKey get() = "PER_PICTURE_$lang"

    private val apiBaseUrl: String get() = "$baseUrl/graphql/nobatch/"
    private val cdnHost get() = "ah-img." + baseUrl.toHttpUrl().topPrivateDomain()
    private val oldVideoHost get() = "cdnio." + baseUrl.toHttpUrl().topPrivateDomain()

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(videoGifInterceptor)
        .addInterceptor(videoWebpInterceptor)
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

    private val videoWebpInterceptor = Interceptor { chain ->
        val response = chain.proceed(chain.request())
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || response.body.contentType()?.type != "video") return@Interceptor response
        val webp = try {
            videoToAnimatedWebp(response.body.bytes())
        } catch (e: RuntimeException) {
            throw IOException("Couldn't read the video", e)
        }
        response.newBuilder()
            .body(webp.asResponseBody(WEBP_MEDIA_TYPE, webp.size))
            .build()
    }

    private val rewriteOctetStream: Interceptor = Interceptor { chain ->
        val originalResponse: Response = chain.proceed(chain.request())
        if (originalResponse.header("Content-Type") == "application/octet-stream" && originalResponse.request.url.encodedPath.endsWith(".webp")) {
            val orgBody = originalResponse.body.source()
            val newBody = orgBody.asResponseBody(WEBP_MEDIA_TYPE)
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
                itemsPerPage = null,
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
        variables = AlbumGetVariables(id, pictureListInput(id, OLDEST, 1)).toJsonElement(),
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
        return SMangaUpdate(detailsParse(album.album.get, listed).apply { url = manga.url }) {
            when {
                !preferences.getBoolean(perPicturePrefKey, false) -> getPartChapters(manga, album, chapters)
                fetchChapters -> getPictureChapters(id, listed)
                else -> chapters
            }
        }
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
                .build(),
            extraInfo = listOf(
                SManga.ExtraInfo("Pictures", data.numberOfPictures.toString()),
                SManga.ExtraInfo("Animated Pictures", data.numberOfAnimatedPictures.toString()),
            ),
            genres = genres,
            thumbnailUrl = data.cover.url,
            language = data.language?.title?.lowercase()?.let { languageTag(it) }?.takeIf { lang == "all" },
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

    // one chapter per picture, in the order setting's order
    private suspend fun getPictureChapters(id: String, listed: Int): List<SChapter> {
        val order = preferences.getString(orderPrefKey, OLDEST)!!
        val first = getPicturePages(id, order, 1..listPageOf(listed), PICTURE_CHAPTER_FIELDS)
        // pages past the album's count, which can be an hour old
        val rest = getPicturePages(id, order, first.size + 1..listPageOf(first.first().info.totalItems), PICTURE_CHAPTER_FIELDS)
        return (first + rest).flatMap { it.items }.mapIndexed { i, picture ->
            SChapter(
                url = picture.url!!,
                name = listOfNotNull(i + 1, picture.title?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" - "),
                chapterNumber = (i + 1).toFloat(),
                dateUpload = (picture.created?.toLong() ?: 0L) * 1000L,
            )
        }.reversed()
    }

    // pictures from..to of the album's picture list in that order, 1-based
    private class Part(val order: String, val from: Int, val to: Int, val url: String, val date: Long)

    private fun part(chapter: SChapter): Part {
        val url = baseUrl.toHttpUrl().resolve(chapter.url)!!
        // ?chunk=N parts of earlier versions
        val chunk = url.queryParameter("chunk")?.toInt()
        if (chunk != null) {
            return Part(OLDEST, (chunk - 1) * PICTURES_PER_PART + 1, chunk * PICTURES_PER_PART, chapter.url, chapter.dateUpload)
        }
        return Part(
            url.queryParameter("order") ?: OLDEST,
            url.queryParameter("from")!!.toInt(),
            url.queryParameter("to")!!.toInt(),
            chapter.url,
            chapter.dateUpload,
        )
    }

    private fun newPart(manga: SManga, order: String, from: Int, to: Int, date: Long): Part {
        val url = baseUrl.toHttpUrl().resolve(manga.url)!!.newBuilder()
            // oldest first parts have no order parameter, as in older versions
            .apply { if (order != OLDEST) addQueryParameter("order", order) }
            .addQueryParameter("from", from.toString())
            .addQueryParameter("to", to.toString())
            .build()
        return Part(order, from, to, "${url.encodedPath}?${url.encodedQuery}", date)
    }

    // Oldest first keeps the parts already listed and puts newer pictures into new parts, so they show as new
    // chapters; the other orders cut every part anew.
    private fun getPartChapters(manga: SManga, album: AlbumGetData, chapters: List<SChapter>): List<SChapter> {
        val order = preferences.getString(orderPrefKey, OLDEST)!!
        val listed = album.picture.list.info.totalItems
        val kept = if (order == OLDEST) keptParts(manga, listed, chapters) else emptyList()
        val created = (album.album.get.created?.toLong() ?: 0L) * 1000L
        val modified = (album.album.get.modified?.toLong() ?: 0L) * 1000L

        val keptEnd = kept.maxOfOrNull { it.to } ?: 0
        val added = (keptEnd + 1..listed step PICTURES_PER_PART).map { from ->
            val to = minOf(from + PICTURES_PER_PART - 1, listed)
            val holdsNewest = when (order) {
                OLDEST -> to == listed
                NEWEST -> from == 1
                else -> false
            }
            // new pictures and the part holding the newest one date from the album's last upload
            newPart(manga, order, from, to, if (kept.isNotEmpty() || holdsNewest) modified else created)
        }

        val parts = (kept + added).sortedBy { it.from }
        return parts.mapIndexed { i, part ->
            SChapter(
                url = part.url,
                name = if (parts.size == 1) "Chapter" else "Part ${i + 1}",
                chapterNumber = (i + 1).toFloat(),
                dateUpload = part.date,
            )
        }.reversed()
    }

    // the oldest first parts already listed
    private fun keptParts(manga: SManga, listed: Int, chapters: List<SChapter>): List<Part> = chapters
        .filter { it.url.startsWith("/albums/") }
        .map(::part)
        .filter { it.order == OLDEST }
        .map { part ->
            // a ?chunk= part running past the list's end now ends there, so later pictures get their own part
            if ("chunk=" in part.url && part.from <= listed && part.to > listed) {
                newPart(manga, OLDEST, part.from, listed, part.date)
            } else {
                part
            }
        }

    // list page holding the picture at this 1-based position
    private fun listPageOf(position: Int) = (position - 1) / PICTURES_PER_PAGE + 1

    private fun pictureListInput(id: String, order: String, page: Int) = Input(
        display = order,
        page = page,
        itemsPerPage = PICTURES_PER_PAGE,
        filters = listOf(Filter(name = "album_id", value = id)),
    )

    // pages of the album's picture list, several per request
    private suspend fun getPicturePages(id: String, order: String, pages: IntRange, fields: String): List<PictureList> = coroutineScope {
        pages.chunked(PAGES_PER_REQUEST).map { batch ->
            async {
                val query = buildString {
                    append("query AlbumListOwnPictures(")
                    append(batch.indices.joinToString { "\$p$it: PictureListInput!" })
                    append(") { picture { ")
                    batch.indices.forEach { append("p$it: list(input: \$p$it) { info { total_items } items { $fields } } ") }
                    append("} }")
                }
                val variables = batch.withIndex().associate { (i, page) -> "p$i" to pictureListInput(id, order, page) }
                val body = graphQLBody(query, "AlbumListOwnPictures", variables)
                val lists = client.post(apiBaseUrl, Fetch.XHR, body).parseGraphQLAs<PictureListsData>().picture
                batch.indices.map { lists.getValue("p$it") }
            }
        }.awaitAll().flatten()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.url.startsWith("/pictures/")) return listOf(Page(0, imageUrl = getPictureUrl(getPicture(chapter))))
        // image chapters of older versions
        if (!chapter.url.startsWith("/albums/")) throw Exception("Refresh the chapter list")

        val part = part(chapter)
        val lists = getPicturePages(albumId(chapter.url), part.order, listPageOf(part.from)..listPageOf(part.to), "url_to_original url_to_video thumbnails { url width height }")
        val pictures = lists.flatMap { it.items }.drop((part.from - 1) % PICTURES_PER_PAGE).take(part.to - part.from + 1)
        // logged-out lists stop at 1000 pictures
        if (pictures.isEmpty() && part.from > lists.first().info.totalItems) throw Exception("Log in via WebView to view these pictures")
        return pictures.mapIndexed { i, picture -> Page(i, imageUrl = getPictureUrl(picture)) }
    }

    private suspend fun getPicture(chapter: SChapter): Picture {
        val segments = baseUrl.toHttpUrl().resolve(chapter.url)!!.pathSegments
        val url = "$baseUrl/api/v1/picture/get".toHttpUrl().newBuilder()
            .addQueryParameter("id", segments[segments.indexOf("id") + 1])
            .build()
        val response = client.get(url, Fetch.XHR.from(getChapterUrl(chapter)), ensureSuccess = false)
        if (response.code == 404) throw Exception(response.parseAs<ApiError>().error)
        return response.parseAs<Picture>()
    }

    override fun getChapterUrl(chapter: SChapter): String = baseUrl.toHttpUrl().resolve(chapter.url)!!.newBuilder().query(null).build().toString()

    private fun getPictureUrl(picture: Picture): String {
        val video = picture.urlToVideo?.resolved()
        return when {
            // older videos have their gif on the image host
            video?.host == oldVideoHost -> {
                val still = picture.thumbnails.largest()?.url?.resolved()
                video.newBuilder()
                    .host(cdnHost)
                    .query(null)
                    .setPathSegment(video.pathSize - 1, video.pathSegments.last().removeSuffix(".mp4") + ".gif")
                    .fragment(still?.toString())
                    .build()
            }

            // other videos have no gif and are read as animated WebP
            video != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> video

            picture.urlToOriginal != null -> picture.urlToOriginal.resolved()

            else -> picture.thumbnails.largest()!!.url.resolved()
        }.toString()
    }

    private fun List<Cover>.largest(): Cover? = maxByOrNull { it.height * it.width }

    private fun String.resolved(): HttpUrl = "https://$cdnHost/".toHttpUrl().resolve(this)!!

    override fun getFilterList(data: JsonElement?): FilterList = getSortFilters(POPULAR_DEFAULT_SORT_STATE, lusLang)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        val orderPref = ListPreference(screen.context).apply {
            key = orderPrefKey
            title = "Picture order"
            entries = orderEntries(preferences.getBoolean(perPicturePrefKey, false))
            entryValues = ORDER_VALUES
            setDefaultValue(OLDEST)
            summary = "%s"
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = perPicturePrefKey
            title = "One chapter per picture"
            setDefaultValue(false)
            setOnPreferenceChangeListener { _, perPicture ->
                orderPref.entries = orderEntries(perPicture as Boolean)
                // redraws the summary with the new entry
                orderPref.summary = null
                orderPref.summary = "%s"
                true
            }
        }.also(screen::addPreference)
    }

    // parts other than oldest first are cut anew on each refresh, so new pictures don't show as new chapters
    private fun orderEntries(perPicture: Boolean) = if (perPicture) {
        arrayOf("Oldest first", "Newest first", "Top rated")
    } else {
        arrayOf("Oldest first", "Newest first, no updates", "Top rated, no updates")
    }

    companion object {
        private const val OLDEST = "date_oldest"
        private const val NEWEST = "date_newest"
        private val ORDER_VALUES = arrayOf(OLDEST, NEWEST, "rating_all_time")
        private val API_PATHS = setOf("graphql", "api")
        private const val PICTURE_CHAPTER_FIELDS = "title url created"
        private val WEBP_MEDIA_TYPE = "image/webp".toMediaType()
    }
}
