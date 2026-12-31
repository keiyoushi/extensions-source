package eu.kanade.tachiyomi.extension.all.luscious

import android.content.SharedPreferences
import android.os.Build
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.utils.languageTag
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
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
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Luscious :
    KeiSource(),
    ConfigurableSource {

    private val lusLang: String get() = toLusLang(lang)

    private val preferences: SharedPreferences by getPreferencesLazy {
        // "position" of older versions, no longer an option
        if (contains(orderPrefKey) && getString(orderPrefKey, null) !in ORDER_VALUES) edit().remove(orderPrefKey).apply()
    }

    private val orderPrefKey get() = "SORT_$lang"
    private val perPicturePrefKey get() = "PER_PICTURE_$lang"

    private val apiUrl: String get() = "$baseUrl/api/v1"
    private val cdnHost get() = "ah-img." + baseUrl.toHttpUrl().topPrivateDomain()
    private val oldVideoHost get() = "cdnio." + baseUrl.toHttpUrl().topPrivateDomain()

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(videoGifInterceptor)
        .addInterceptor(videoWebpInterceptor)
        .addNetworkInterceptor(rewriteOctetStream)
        .rateLimit(40, 10.seconds) { it.pathSegments.firstOrNull() == "api" }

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
        // /albums/<slug>_<id>/, /pictures/album/<slug>_<id>/id/<picture id>/
        val album = when (url.pathSegments[0]) {
            "albums" -> url.pathSegments.getOrNull(1)
            "pictures" -> url.pathSegments.getOrNull(2)?.takeIf { url.pathSegments[1] == "album" }
            else -> return null
        }
        val id = album?.substringAfterLast("_")?.toLongOrNull()?.toString() ?: return null
        return detailsParse(getAlbum(id)).apply { initialized = true }
    }

    private fun buildAlbumListRequestInput(page: Int, filters: FilterList, query: String = ""): Input {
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
        return Input(
            display = sortByFilter.selected,
            page = page,
            itemsPerPage = ALBUMS_PER_PAGE,
            filters = mutableListOf<Filter>().apply {
                if (contentTypeFilter.selected != FILTER_VALUE_IGNORE) {
                    add(contentTypeFilter.toJsonObject("content_id"))
                }

                val languageIds = listOfNotNull(lusLang.takeIf { it != FILTER_VALUE_IGNORE }) + languagesFilter.selected
                if (languageIds.isNotEmpty()) {
                    add(Filter(name = "language_ids", value = languageIds.joinToString("") { "+$it" }))
                }

                if (albumTypeFilter.selected != FILTER_VALUE_IGNORE) {
                    add(albumTypeFilter.toJsonObject("album_type"))
                } else if (languageIds.isNotEmpty()) {
                    // the site ignores language_ids without it
                    add(Filter(name = "album_type", value = "manga"))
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

                if (interestsFilter.selected.isNotEmpty()) {
                    add(interestsFilter.toJsonObject("audience_ids"))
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
        )
    }

    private suspend fun getAlbumList(page: Int, filters: FilterList, query: String = ""): MangasPage {
        val list = client.post("$apiUrl/album/list", Fetch.XHR, buildAlbumListRequestInput(page, filters, query).toJsonRequestBody(), ensureSuccess = false).orSiteError().parseAs<AlbumList>()
        return MangasPage(
            list.items.map { SManga(url = it.url, title = it.title, thumbnailUrl = it.cover.url) },
            list.info.hasNextPage,
        )
    }

    private fun albumId(url: String) = baseUrl.toHttpUrl().resolve(url)!!.pathSegments[1].substringAfterLast("_")

    // the album and the first page of its pictures, in the site's order `display`
    private class ListedAlbum(val album: FullAlbum, val display: String, val firstPage: PictureList) {
        val listed = firstPage.info.totalItems
        val isCut = listed == LOGGED_OUT_LIMIT && album.numberOfPictures > listed
    }

    private suspend fun getAlbum(id: String, display: String = READING_ORDER): ListedAlbum = coroutineScope {
        val album = async { getApi("album/get", id, Fetch.XHR).parseAs<FullAlbum>() }
        val pictures = async { getPicturePage(id, display, 1, PICTURES_PER_PAGE) }
        ListedAlbum(album.await(), display, pictures.await())
    }

    private suspend fun getApi(path: String, id: String, fetch: Fetch): Response {
        val url = "$apiUrl/$path".toHttpUrl().newBuilder().addQueryParameter("id", id).build()
        return client.get(url, fetch, ensureSuccess = false).orSiteError()
    }

    // fails with the site's own message: a deleted album, a filter that needs a login
    private fun Response.orSiteError(): Response {
        if ((code == 403 || code == 404) && body.contentType()?.subtype == "json") throw Exception(parseAs<ApiError>().error)
        if (!isSuccessful) {
            close()
            throw HttpException(code)
        }
        return this
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val id = albumId(manga.url)
        val album = getAlbum(id)
        return SMangaUpdate(detailsParse(album).apply { url = manga.url }) {
            when {
                !preferences.getBoolean(perPicturePrefKey, false) -> getPartChapters(manga, album, chapters)
                fetchChapters -> getPictureChapters(id, album)
                else -> chapters
            }
        }
    }

    private fun detailsParse(listedAlbum: ListedAlbum): SManga {
        val data = listedAlbum.album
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
                .description(if (listedAlbum.isCut) "Log in via WebView to list all ${data.numberOfPictures} pictures" else null)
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
        val related = getApi("album/list_related", id, Fetch.XHR).parseAs<AlbumRelated>()
        return listOfNotNull(
            related.moreLikeThis,
            related.itemsLikedLikeThis,
            related.itemsCreatedByThisUser,
        ).flatten().map { SManga(url = it.url, title = it.title, thumbnailUrl = it.cover.url) }
    }

    // The album's pictures in one of the order setting's orders: the positions the site lists, and its name for the
    // order. It has no oldest first for picture sets, so theirs is newest first read backwards.
    private class Listing(val display: String, val positions: IntRange, val reversed: Boolean = false)

    private fun listing(listedAlbum: ListedAlbum, order: String): Listing {
        val listed = listedAlbum.listed
        return when {
            order != OLDEST -> Listing(order, 1..listed)
            listedAlbum.album.isManga -> Listing(READING_ORDER, 1..listed)
            else -> {
                val last = if (listedAlbum.isCut) listedAlbum.album.numberOfPictures else listed
                Listing(NEWEST, last - listed + 1..last, reversed = true)
            }
        }
    }

    // the listed pictures at positions from..to
    private suspend fun getPictures(id: String, album: ListedAlbum, listing: Listing, from: Int, to: Int): List<Picture> {
        val positions = maxOf(from, listing.positions.first)..minOf(to, listing.positions.last)
        if (positions.isEmpty()) return emptyList()
        val last = listing.positions.last
        val indexes = if (listing.reversed) last - positions.last..last - positions.first else positions.first - 1..<positions.last
        // only logged-in lists are longer, and only those can have larger pages
        val perPage = if (listing.positions.count() > LOGGED_OUT_LIMIT) PICTURES_PER_PAGE_LOGGED_IN else PICTURES_PER_PAGE
        val pictures = coroutineScope {
            (indexes.first / perPage..indexes.last / perPage)
                .map {
                    async {
                        if (it == 0 && perPage == PICTURES_PER_PAGE && listing.display == album.display) {
                            album.firstPage.items
                        } else {
                            getPicturePage(id, listing.display, it + 1, perPage).items
                        }
                    }
                }
                .awaitAll()
                .flatten()
        }.drop(indexes.first % perPage).take(indexes.count())
        return if (listing.reversed) pictures.reversed() else pictures
    }

    private suspend fun getPicturePage(id: String, display: String, page: Int, perPage: Int): PictureList {
        val input = Input(display, page, perPage, listOf(Filter(name = "album_id", value = id)))
        return client.post("$apiUrl/picture/list_in_album", Fetch.XHR, input.toJsonRequestBody()).parseAs()
    }

    // one chapter per picture, in the order setting's order
    private suspend fun getPictureChapters(id: String, album: ListedAlbum): List<SChapter> {
        val listing = listing(album, preferences.getString(orderPrefKey, OLDEST)!!)
        val first = listing.positions.first
        return getPictures(id, album, listing, first, listing.positions.last).mapIndexed { i, picture ->
            SChapter(
                url = picture.url!!,
                name = listOfNotNull(first + i, picture.title?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" - "),
                number = (first + i).toDouble(),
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
    // chapters, and older ones too: logged out, only a picture set's newest are listed. The other orders cut every part anew.
    private fun getPartChapters(manga: SManga, album: ListedAlbum, chapters: List<SChapter>): List<SChapter> {
        val order = preferences.getString(orderPrefKey, OLDEST)!!
        val positions = listing(album, order).positions
        val kept = if (order == OLDEST) keptParts(manga, positions.last, chapters) else emptyList()
        val created = (album.album.created?.toLong() ?: 0L) * 1000L
        val modified = (album.album.modified?.toLong() ?: 0L) * 1000L

        val keptStart = kept.minOfOrNull { it.from } ?: positions.first
        val keptEnd = kept.maxOfOrNull { it.to } ?: (positions.first - 1)
        val added = listOf(positions.first..<keptStart, keptEnd + 1..positions.last).flatMap { missing ->
            (missing step PICTURES_PER_PART).map { from ->
                val to = minOf(from + PICTURES_PER_PART - 1, missing.last)
                val holdsNewest = when (order) {
                    OLDEST -> to == positions.last
                    NEWEST -> from == 1
                    else -> false
                }
                // new pictures and the part holding the newest one date from the album's last upload
                newPart(manga, order, from, to, if (holdsNewest || (kept.isNotEmpty() && from > keptEnd)) modified else created)
            }
        }

        val parts = (kept + added).sortedBy { it.from }
        return parts.mapIndexed { i, part ->
            SChapter(
                url = part.url,
                name = if (parts.size == 1) "Chapter" else "Part ${i + 1}",
                number = (i + 1).toDouble(),
                dateUpload = part.date,
            )
        }.reversed()
    }

    // the oldest first parts already listed
    private fun keptParts(manga: SManga, last: Int, chapters: List<SChapter>): List<Part> = chapters
        .filter { it.url.startsWith("/albums/") }
        .map(::part)
        .filter { it.order == OLDEST }
        .map { part ->
            // a ?chunk= part running past the list's end now ends there, so later pictures get their own part
            if ("chunk=" in part.url && part.from <= last && part.to > last) {
                newPart(manga, OLDEST, part.from, last, part.date)
            } else {
                part
            }
        }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.url.startsWith("/pictures/")) return listOf(Page(0, imageUrl = getPictureUrl(getPicture(chapter))))
        // image chapters of older versions
        if (!chapter.url.startsWith("/albums/")) throw Exception("Refresh the chapter list")

        val part = part(chapter)
        val id = albumId(chapter.url)
        val album = getAlbum(id, if (part.order == OLDEST) READING_ORDER else part.order)
        val pictures = getPictures(id, album, listing(album, part.order), part.from, part.to)
        if (pictures.isEmpty() && album.isCut) throw Exception("Log in via WebView to view these pictures")
        return pictures.mapIndexed { i, picture -> Page(i, imageUrl = getPictureUrl(picture)) }
    }

    private suspend fun getPicture(chapter: SChapter): Picture {
        val segments = baseUrl.toHttpUrl().resolve(chapter.url)!!.pathSegments
        return getApi("picture/get", segments[segments.indexOf("id") + 1], Fetch.XHR.from(getChapterUrl(chapter))).parseAs()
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
        private const val READING_ORDER = "position"
        private const val ALBUMS_PER_PAGE = 30
        private const val PICTURES_PER_PAGE = 50
        private const val PICTURES_PER_PAGE_LOGGED_IN = 1000
        private const val PICTURES_PER_PART = 1000

        // pictures the site lists of an album when logged out
        private const val LOGGED_OUT_LIMIT = 1000
        private val WEBP_MEDIA_TYPE = "image/webp".toMediaType()
    }
}
