package eu.kanade.tachiyomi.multisrc.kemono

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.LruCache
import android.widget.Toast
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.multisrc.kemono.KemonoCreatorDto.Companion.serviceName
import eu.kanade.tachiyomi.multisrc.kemono.rar.CancelSignal
import eu.kanade.tachiyomi.multisrc.kemono.rar.OkHttpRangeSeeker
import eu.kanade.tachiyomi.multisrc.kemono.rar.RarSolidSessionPool
import eu.kanade.tachiyomi.multisrc.kemono.rar.extractEntry
import eu.kanade.tachiyomi.multisrc.kemono.rar.indexRemoteRar
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.applicationContext
import keiyoushi.utils.getIntOrNull
import keiyoushi.utils.getPreferences
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonString
import keiyoushi.zip.dataRange
import keiyoushi.zip.range
import keiyoushi.zip.rangeSource
import keiyoushi.zip.readEntry
import keiyoushi.zip.zipDirectory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

abstract class Kemono :
    KeiSource(),
    ConfigurableSource {
    open val getTypes: List<String> = emptyList()

    private val preferences = getPreferences()
    private val baseApiUrl get() = "$baseUrl/api/v1"
    private val imgUrl get() = baseUrl.replace("//", "//img.")
    protected open val iconsOnImgHost = true
    private val iconUrl get() = if (iconsOnImgHost) imgUrl else baseUrl
    private val hasFancards get() = "Pixiv Fanbox" in getTypes
    private val currentType: String
        get() = preferences.getString(INCLUDE_TYPE, "auto") ?: "auto"

    private val rarSolidCacheDir by lazy {
        File(
            applicationContext.externalCacheDir ?: applicationContext.cacheDir,
            "rar_solid_cache_${name.lowercase()}",
        )
    }
    private val rarSolidSessions by lazy {
        RarSolidSessionPool(
            cacheDir = rarSolidCacheDir,
            maxDiskCacheBytes = parseSolidDiskCacheBytes(
                preferences.getString(CACHE_SOLID_ARCHIVE_SIZE_PREF, CACHE_SOLID_ARCHIVE_SIZE_DEFAULT),
            ),
            maxArchiveDiskCacheBytes = parseSolidDiskCacheBytes(
                preferences.getString(
                    CACHE_SOLID_ARCHIVE_FILE_SIZE_PREF,
                    CACHE_SOLID_ARCHIVE_FILE_SIZE_DEFAULT,
                ),
            ),
        )
    }
    private val rarMemorySolidSessions by lazy { RarSolidSessionPool() }
    private val rarIndexCache = LruCache<String, IndexedRar>(20)
    private val rarIndexLocks = ConcurrentHashMap<String, Any>()

    private val sevenZipSolidCacheDir by lazy {
        File(
            applicationContext.externalCacheDir ?: applicationContext.cacheDir,
            "7z_solid_cache_${name.lowercase()}",
        )
    }
    private val sevenZipSolidSessions by lazy {
        SevenZipSolidSessionPool(
            cacheDir = sevenZipSolidCacheDir,
            maxDiskCacheBytes = parseSolidDiskCacheBytes(
                preferences.getString(CACHE_SOLID_ARCHIVE_SIZE_PREF, CACHE_SOLID_ARCHIVE_SIZE_DEFAULT),
            ),
            maxArchiveDiskCacheBytes = parseSolidDiskCacheBytes(
                preferences.getString(
                    CACHE_SOLID_ARCHIVE_FILE_SIZE_PREF,
                    CACHE_SOLID_ARCHIVE_FILE_SIZE_DEFAULT,
                ),
            ),
        )
    }

    private fun parseSolidDiskCacheBytes(rawValue: String?): Long {
        val mb = rawValue?.trim()?.toLongOrNull()?.coerceAtLeast(0L) ?: 400L
        if (mb == 0L) return Long.MAX_VALUE
        val bytesPerMb = 1024L * 1024L
        return if (mb >= Long.MAX_VALUE / bytesPerMb) Long.MAX_VALUE else mb * bytesPerMb
    }
    private val sevenZipMemorySolidSessions by lazy { SevenZipSolidSessionPool() }
    private val sevenZipIndexCache = LruCache<String, IndexedSevenZip>(20)
    private val sevenZipIndexLocks = ConcurrentHashMap<String, Any>()

    @Volatile
    private var fileServersUnreachable = false

    private val hostPacers = ConcurrentHashMap<String, HostPacer>()

    override fun OkHttpClient.Builder.configureClient() = apply {
        // Isolate from the app's shared Dispatcher so concurrent source downloads and DoH aren't
        // starved, and raise maxRequestsPerHost to match Mihon/Komikku's 1..15 page concurrency.
        dispatcher(
            Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 15
            },
        )
        addInterceptor(::zipInterceptor)
        addInterceptor(::rarInterceptor)
        addInterceptor(::sevenZipInterceptor)
        addInterceptor(::apiAcceptInterceptor)
        addInterceptor(::thumbnailFallbackInterceptor)
        addInterceptor(::adaptiveRateLimitInterceptor)

        cache(
            Cache(
                directory = File(
                    applicationContext.externalCacheDir ?: applicationContext.cacheDir,
                    "network_cache_${name.lowercase()}",
                ),
                maxSize = 50L * 1024 * 1024, // 50 MiB
            ),
        )
        // Keep pooled HTTP/2 connections alive and detect dead sockets quickly during long downloads
        pingInterval(20.seconds)
        readTimeout(5.minutes)
    }

    private fun apiAcceptInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.pathSegments.firstOrNull() != "api") return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("Accept", "text/css").build())
    }

    // Self-tuning per-host pacer: starts unthrottled, measures the host's actual sustainable
    // interval when recovering from a 429, and slowly eases back toward full speed on successes.
    private class HostPacer {
        private var intervalMs = 0L
        private var lastDispatchMs = 0L
        private var cooldownUntilMs = 0L
        private var backingOff = false
        private var windowStartMs = 0L
        private var lastSuccessMs = 0L
        private var windowSuccesses = 0

        fun waitForTurn(chain: Interceptor.Chain) {
            while (true) {
                if (chain.call().isCanceled()) throw IOException("Canceled")
                val waitMs = synchronized(this) {
                    val now = SystemClock.elapsedRealtime()
                    val readyAt = maxOf(
                        if (intervalMs > 0L) lastDispatchMs + intervalMs else 0L,
                        cooldownUntilMs,
                    )
                    if (now >= readyAt) {
                        lastDispatchMs = now
                        0L
                    } else {
                        readyAt - now
                    }
                }
                if (waitMs <= 0L) return
                try {
                    Thread.sleep(minOf(waitMs, 250L))
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Canceled", e)
                }
            }
        }

        fun onSuccess() {
            synchronized(this) {
                val now = SystemClock.elapsedRealtime()
                if (now < cooldownUntilMs) return
                if (backingOff) {
                    backingOff = false
                    if (windowSuccesses > 0) {
                        val measured = (now - windowStartMs) / windowSuccesses
                        intervalMs = maxOf(measured, intervalMs).coerceIn(100L, MAX_INTERVAL_MS)
                    }
                    windowStartMs = now
                    windowSuccesses = 1
                } else {
                    if (windowSuccesses == 0 || now - lastSuccessMs > IDLE_RESET_MS) {
                        windowStartMs = now
                        windowSuccesses = 0
                    }
                    windowSuccesses++
                    if (intervalMs > 0L) {
                        intervalMs = (intervalMs - 20L).coerceAtLeast(0L)
                    }
                }
                lastSuccessMs = now
            }
        }

        fun onRateLimited(retryAfterMs: Long) = synchronized(this) {
            val now = SystemClock.elapsedRealtime()
            val until = now + retryAfterMs
            if (!backingOff) {
                backingOff = true
                intervalMs = if (intervalMs == 0L) 500L else (intervalMs * 5 / 4).coerceAtMost(MAX_INTERVAL_MS)
            }
            cooldownUntilMs = maxOf(cooldownUntilMs, until)
        }
    }

    private fun adaptiveRateLimitInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        // Separate /api/ from /icons/ on the main host so cover loading never delays API calls
        val key = if (request.url.pathSegments.firstOrNull() == "api") {
            "${request.url.host}/api"
        } else {
            request.url.host
        }
        val pacer = hostPacers.computeIfAbsent(key) { HostPacer() }

        for (attempt in 0..MAX_429_RETRIES) {
            pacer.waitForTurn(chain)

            val response = chain.proceed(request)
            if (response.code == 429 && attempt < MAX_429_RETRIES) {
                val retryAfterMs = (
                    response.header("Retry-After")?.toLongOrNull()?.times(1000L)
                        ?: ((2L shl attempt) * 1000L)
                    ).coerceIn(1000L, 30_000L)
                response.close()
                pacer.onRateLimited(retryAfterMs)
                continue
            }

            if (response.isSuccessful) pacer.onSuccess()
            return response
        }

        throw IOException("Rate limit retries exhausted")
    }

    private fun thumbnailFallbackInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val fallbackUrl = request.url.toThumbnailUrl()
            ?: return chain.proceed(request)

        if (!preferences.getBoolean(FALLBACK_LOW_RES_IMG, true)) {
            return chain.proceed(request)
        }

        // Skip nX file servers once unreachable for the session; tX temp_url servers are distinct
        val isFileServer = request.url.pathSegments.firstOrNull() == "data"
        var failedWithIo = false
        if (!isFileServer || !fileServersUnreachable) {
            try {
                val response = chain.proceed(request)
                if (response.isSuccessful || response.code == 429) return response
                response.close()
            } catch (e: IOException) {
                if (chain.call().isCanceled()) throw e
                failedWithIo = true
            }
        }

        val fallbackResponse = chain.proceed(request.newBuilder().url(fallbackUrl).build())
        if (isFileServer && failedWithIo && fallbackResponse.isSuccessful) {
            fileServersUnreachable = true
        }
        return fallbackResponse
    }

    private fun HttpUrl.toThumbnailUrl(): HttpUrl? = when {
        pathSegments.firstOrNull() == "data" && encodedPath.isImageFile() ->
            "$imgUrl/thumbnail$encodedPath".toHttpUrl()
        pathSegments.firstOrNull() == "f" && fragment?.isImageFile() == true ->
            "$imgUrl/thumbnail/data$fragment".toHttpUrl()
        else -> null
    }

    override suspend fun getPopularManga(page: Int): MangasPage = getSearchMangaList(page, "", getFilterList(null))

    override suspend fun getLatestUpdates(page: Int): MangasPage = getSearchMangaList(page, "", getLatestUpdatesFilterList(getTypes))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        var isPostsMode = false
        var sort = "pop" to "desc"
        val typeIncluded = HashSet<String>()
        val typeExcluded = HashSet<String>()
        var fav: Boolean? = null

        filters.forEach { filter ->
            when (filter) {
                is SearchModeFilter -> isPostsMode = filter.isPostsMode

                is SortFilter -> sort = filter.getValue() to if (filter.state!!.ascending) "asc" else "desc"

                is TypeFilter -> filter.state.forEach {
                    if (it.isIncluded()) {
                        typeIncluded.add(it.value)
                    } else if (it.isExcluded()) {
                        typeExcluded.add(it.value)
                    }
                }

                is FavoritesFilter -> fav = when (filter.state.firstOrNull()?.state) {
                    1 -> true
                    2 -> false
                    else -> null
                }

                else -> {}
            }
        }

        val trimmedQuery = query.trim()
        return if (isPostsMode) {
            searchPosts(page, trimmedQuery, typeIncluded, typeExcluded, fav)
        } else {
            searchCreators(page, trimmedQuery, sort, typeIncluded, typeExcluded, fav)
        }
    }

    private suspend fun searchCreators(
        page: Int,
        query: String = "",
        sort: Pair<String, String> = "pop" to "desc",
        typeIncluded: Set<String> = emptySet(),
        typeExcluded: Set<String> = emptySet(),
        fav: Boolean? = null,
    ): MangasPage {
        val (allCreators, favoritesMap) = coroutineScope {
            val favoritesDeferred = if (fav != null) {
                async {
                    fetchFavorites<KemonoFavoritesDto>("artist")
                        .associate { (it.service to it.id) to it.favedSeq }
                }
            } else {
                null
            }

            val cacheControl = CacheControl.Builder().maxStale(30.minutes).build()
            val creators = client.get("$baseApiUrl/creators", Fetch.XHR, cacheControl)
                .parseAs<List<KemonoCreatorDto>>()

            creators to favoritesDeferred?.await().orEmpty()
        }

        val filtered = allCreators.filter { creator ->
            if (creator.service.equals(DISCORD, ignoreCase = true)) return@filter false
            val sName = creator.service.serviceName().lowercase()
            val matchesType = (typeIncluded.isEmpty() || sName in typeIncluded) && sName !in typeExcluded
            val matchesFav = when (fav) {
                true -> (creator.service to creator.id) in favoritesMap
                false -> (creator.service to creator.id) !in favoritesMap
                null -> true
            }
            val matchesQuery = query.isEmpty() ||
                creator.name.contains(query, ignoreCase = true) ||
                creator.publicId?.contains(query, ignoreCase = true) == true ||
                creator.id == query

            matchesType && matchesFav && matchesQuery
        }

        val comparator: Comparator<KemonoCreatorDto> = when (sort.first) {
            "pop" -> compareBy { it.favorited }
            "tit" -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            "serv" -> compareBy { it.service }
            "new" -> compareBy { it.indexedDate }
            "fav" -> {
                if (fav != true) throw Exception("Please check 'Favorites Only' Filter")
                compareBy { favoritesMap[it.service to it.id] ?: 0L }
            }
            else -> compareBy { it.updatedDate }
        }

        val sorted = filtered.sortedWith(if (sort.second == "desc") comparator.reversed() else comparator)

        val startIndex = (page - 1) * PAGE_CREATORS_LIMIT
        if (startIndex >= sorted.size) {
            return MangasPage(emptyList(), false)
        }
        val endIndex = minOf(startIndex + PAGE_CREATORS_LIMIT, sorted.size)

        val final = sorted.subList(startIndex, endIndex).map { it.toSManga(iconUrl) }
        return MangasPage(final, endIndex < sorted.size)
    }

    private suspend fun searchPosts(
        page: Int,
        query: String,
        typeIncluded: Set<String>,
        typeExcluded: Set<String>,
        fav: Boolean?,
    ): MangasPage {
        val datePref = preferences.getString(POST_DATE_PREF, POST_DATE_PUBLISHED)!!

        fun KemonoPostDto.isListed(): Boolean {
            val sName = service.serviceName().lowercase()
            return (typeIncluded.isEmpty() || sName in typeIncluded) &&
                sName !in typeExcluded &&
                hasContent(currentType != "archives", currentType != "images")
        }

        if (fav == true) {
            val favorites = fetchFavorites<KemonoPostDto>("post")
                .filter { it.isListed() && it.matches(query) }
                .sortedByDescending { it.favedSeq }

            val startIndex = (page - 1) * PAGE_POST_LIMIT
            if (startIndex >= favorites.size) {
                return MangasPage(emptyList(), false)
            }
            val endIndex = minOf(startIndex + PAGE_POST_LIMIT, favorites.size)

            val mangas = favorites.subList(startIndex, endIndex)
                .map { it.toSManga(creator = null, baseUrl = baseUrl, imgUrl = imgUrl, iconUrl = iconUrl, datePref = datePref) }
            return MangasPage(mangas, endIndex < favorites.size)
        }

        val url = baseApiUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("posts")
            addQueryParameter("o", ((page - 1) * PAGE_POST_LIMIT).toString())
            if (query.isNotEmpty()) addQueryParameter("q", query)
        }.build()

        val (posts, favorited) = coroutineScope {
            val favoritesDeferred = if (fav == false) {
                async { fetchFavorites<KemonoPostDto>("post").mapTo(HashSet()) { it.postPath } }
            } else {
                null
            }
            val fetchedPosts = client.get(url, Fetch.XHR).parseAs<JsonElement>()
                .let { (it as? JsonObject)?.get("posts") ?: it }
                .parseAs<List<KemonoPostDto>>()
            fetchedPosts to favoritesDeferred?.await().orEmpty()
        }

        val mangas = posts
            .filter { it.isListed() && it.postPath !in favorited }
            .map { it.toSManga(creator = null, baseUrl = baseUrl, imgUrl = imgUrl, iconUrl = iconUrl, datePref = datePref) }

        return MangasPage(mangas, posts.size == PAGE_POST_LIMIT)
    }

    private suspend inline fun <reified T> fetchFavorites(type: String): List<T> {
        val url = "$baseApiUrl/account/favorites?type=$type"
        return client.get(url, Fetch.XHR, ensureSuccess = false).use { response ->
            if (response.code == 401) throw Exception("Log in via WebView to use Favorites")
            if (!response.isSuccessful) throw HttpException(response.code)
            response.parseAs()
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val segments = url.pathSegments.filter(String::isNotEmpty)
        if (segments.size < 3 || segments[0] == DISCORD || segments[1] != "user") return null
        val (service, _, user) = segments

        return when (segments.size) {
            3 -> fetchCreatorOrNull(service, user)?.toSManga(iconUrl)
            5 if segments[3] == "post" -> coroutineScope {
                val postPath = "/$service/user/$user/post/${segments[4]}"
                val creatorDeferred = async { fetchCreatorOrNull(service, user) }
                val post = fetchPostOrNull(postPath) ?: return@coroutineScope null
                val datePref = preferences.getString(POST_DATE_PREF, POST_DATE_PUBLISHED)!!
                post.toSManga(creatorDeferred.await()?.name, baseUrl, imgUrl, iconUrl, datePref).apply {
                    initialized = true
                }
            }
            else -> null
        }
    }

    override val supportsRelatedMangas = true

    override suspend fun fetchRelatedMangaList(manga: SManga): List<SManga> {
        val segments = getMangaUrl(manga).toHttpUrl().pathSegments.filter(String::isNotEmpty)
        if (segments.size < 3 || segments[1] != "user") return emptyList()
        val (service, _, user) = segments

        return coroutineScope {
            val linksDeferred = async { fetchLinks(service, user) }
            val creator = if (segments.size == 5 && segments[3] == "post") {
                fetchCreatorOrNull(service, user)
            } else {
                null
            }
            (listOfNotNull(creator) + linksDeferred.await())
                .distinctBy { it.service to it.id }
                .map { it.toSManga(iconUrl) }
        }
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val segments = getMangaUrl(manga).toHttpUrl().pathSegments.filter(String::isNotEmpty)
        val (service, _, user) = segments
        val datePref = preferences.getString(POST_DATE_PREF, POST_DATE_PUBLISHED)!!
        val includeImages = currentType != "archives"
        val includeArchives = currentType != "images"

        if (segments.size == 5 && segments[3] == "post") {
            return coroutineScope {
                val creatorDeferred = if (fetchDetails) async { fetchCreatorOrNull(service, user) } else null
                val post = fetchPost(manga.url)
                val updatedManga = if (fetchDetails) {
                    post.toSManga(creatorDeferred?.await()?.name ?: manga.author, baseUrl, imgUrl, iconUrl, datePref)
                } else {
                    manga
                }
                val updatedChapters = if (fetchChapters) {
                    if (post.hasContent(includeImages, includeArchives)) {
                        listOf(
                            post.toSChapter(datePref).apply {
                                name = "Post"
                                chapter_number = 1f
                            },
                        )
                    } else {
                        emptyList()
                    }
                } else {
                    chapters
                }
                SMangaUpdate(updatedManga, updatedChapters)
            }
        }

        return coroutineScope {
            val detailsDeferred = if (fetchDetails) {
                async { fetchCreatorDetails(manga, service, user) }
            } else {
                null
            }
            val chaptersDeferred = if (fetchChapters) {
                async { fetchChapterList(manga, service, user, chapters, datePref, includeImages, includeArchives) }
            } else {
                null
            }

            val chapterResult = chaptersDeferred?.await()
            val updatedManga = (detailsDeferred?.await() ?: manga).apply {
                if (chapterResult?.fetchedPages != null) {
                    memo = JsonObject(
                        memo + mapOf(
                            FETCHED_PAGES_MEMO to JsonPrimitive(chapterResult.fetchedPages),
                            FETCHED_DATE_MEMO to JsonPrimitive(datePref),
                            FETCHED_IMAGES_MEMO to JsonPrimitive(if (includeImages) 1 else 0),
                            FETCHED_ARCHIVES_MEMO to JsonPrimitive(if (includeArchives) 1 else 0),
                        ),
                    )
                }
            }
            SMangaUpdate(updatedManga, chapterResult?.chapters ?: chapters)
        }
    }

    private suspend fun fetchCreatorDetails(manga: SManga, service: String, user: String): SManga = coroutineScope {
        val profileDeferred = async { fetchCreatorOrNull(service, user) }
        val tagsDeferred = async { fetchOptionalList<KemonoTagDto>("$baseApiUrl/$service/user/$user/tags") }
        val announcementsDeferred = async { fetchOptionalList<KemonoAnnouncementDto>("$baseApiUrl/$service/user/$user/announcements") }
        val linksDeferred = async { fetchLinks(service, user) }

        val creator = profileDeferred.await() ?: return@coroutineScope manga
        creator.toDetailedSManga(
            baseUrl = baseUrl,
            imgUrl = iconUrl,
            tags = tagsDeferred.await(),
            announcements = announcementsDeferred.await(),
            links = linksDeferred.await(),
        ).apply {
            memo = manga.memo
        }
    }

    private class ChapterListResult(
        val chapters: List<SChapter>,
        val fetchedPages: Int?,
    )

    private suspend fun fetchChapterList(
        manga: SManga,
        service: String,
        user: String,
        chapters: List<SChapter>,
        datePref: String,
        includeImages: Boolean,
        includeArchives: Boolean,
    ): ChapterListResult = coroutineScope {
        val pages = preferences.getString(POST_PAGES_PREF, POST_PAGES_DEFAULT)
            ?.toIntOrNull()
            ?.coerceIn(1, POST_PAGES_MAX)
            ?: POST_PAGES_DEFAULT.toInt()

        val showFancards = service == "fanbox" && hasFancards && preferences.getBoolean(SHOW_FANCARDS_PREF, false)
        val postChapters = chapters.filterNot { it.url.endsWith("/fancards") }
        val fetchedPages = manga.memo.getIntOrNull(FETCHED_PAGES_MEMO) ?: 0
        val fetchedDatePref = manga.memo[FETCHED_DATE_MEMO]?.stringOrNull
        val fetchedIncludeImages = manga.memo.getIntOrNull(FETCHED_IMAGES_MEMO)?.let { it == 1 }
        val fetchedIncludeArchives = manga.memo.getIntOrNull(FETCHED_ARCHIVES_MEMO)?.let { it == 1 }

        val dateChanged = fetchedDatePref != null && fetchedDatePref != datePref
        val contentChanged = (fetchedIncludeImages != null && fetchedIncludeImages != includeImages) ||
            (fetchedIncludeArchives != null && fetchedIncludeArchives != includeArchives)
        val newOnly = fetchedPages == pages && !dateChanged && !contentChanged && postChapters.isNotEmpty()
        val known = postChapters.mapTo(HashSet()) { it.url }

        val fancardsDeferred = if (showFancards) async { fetchFancardsChapter(user) } else null

        var offset = 0
        var hasNextPage = true
        val newPosts = ArrayList<SChapter>()
        val maxPages = if (newOnly) POST_PAGES_MAX else pages
        var matchedUrl: String? = null

        while (hasNextPage && offset < maxPages * PAGE_POST_LIMIT) {
            val page: List<KemonoPostDto> = retry("$baseApiUrl${manga.url}/posts?o=$offset").parseAs()
            for (post in page) {
                val chapter = post.toSChapter(datePref)
                if (newOnly && chapter.url in known) {
                    matchedUrl = chapter.url
                    break
                }
                if (post.hasContent(includeImages, includeArchives)) {
                    newPosts.add(chapter)
                }
            }
            if (matchedUrl != null) break
            offset += PAGE_POST_LIMIT
            hasNextPage = page.size == PAGE_POST_LIMIT
        }

        val combined = when {
            matchedUrl != null -> {
                // Drop any cached head posts that were deleted upstream before matchedUrl
                val remainingCached = postChapters.dropWhile { it.url != matchedUrl }
                newPosts + remainingCached
            }
            dateChanged || contentChanged -> newPosts
            else -> {
                val loaded = newPosts.mapTo(HashSet()) { it.url }
                newPosts + postChapters.filter { it.url !in loaded }
            }
        }

        combined.forEachIndexed { index, chapter ->
            chapter.chapter_number = (combined.size - index).toFloat()
        }

        val fancardsChapter = fancardsDeferred?.await()?.apply {
            chapter_number = 0f
        }

        val finalChapters = if (fancardsChapter != null) {
            combined + fancardsChapter
        } else {
            combined
        }

        val needsMemoUpdate = !newOnly || fetchedIncludeImages == null || fetchedIncludeArchives == null
        ChapterListResult(finalChapters, if (needsMemoUpdate) pages else null)
    }

    private suspend fun fetchFancardsChapter(user: String): SChapter? {
        val fancards = fetchOptionalList<KemonoFancardDto>("$baseApiUrl/fanbox/user/$user/fancards")
            .filter { it.isValidImage }
        if (fancards.isEmpty()) return null

        return SChapter.create().apply {
            url = "/fanbox/user/$user/fancards"
            name = "Fancards"
            date_upload = fancards.maxOfOrNull { it.addedDate } ?: 0L
        }
    }

    private suspend fun fetchCreatorOrNull(service: String, user: String): KemonoCreatorDto? {
        val profileUrl = baseApiUrl.toHttpUrl().newBuilder()
            .addPathSegment(service)
            .addPathSegment("user")
            .addPathSegment(user)
            .addPathSegment("profile")
            .build()

        return client.get(profileUrl, Fetch.XHR, ensureSuccess = false).use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) throw HttpException(response.code)
            response.parseAs()
        }
    }

    private suspend fun fetchPost(path: String): KemonoPostDto = client.get("$baseApiUrl$path", Fetch.XHR).parseAs<JsonObject>().toPost()

    private suspend fun fetchPostOrNull(path: String): KemonoPostDto? = client.get("$baseApiUrl$path", Fetch.XHR, ensureSuccess = false).use { response ->
        if (response.code == 404) return null
        if (!response.isSuccessful) throw HttpException(response.code)
        response.parseAs<JsonObject>().toPost()
    }

    // Kemono and Coomer wrap the post and list file servers next to it; Pawchive returns the post itself
    private fun JsonObject.toPost(): KemonoPostDto {
        if ("post" !in this) return parseAs()
        val response = parseAs<KemonoPostResponseDto>()
        return response.post.apply { fillServers(response.servers) }
    }

    private suspend fun fetchLinks(service: String, user: String): List<KemonoCreatorDto> = fetchOptionalList<KemonoCreatorDto>("$baseApiUrl/$service/user/$user/links")
        .filter { it.service != DISCORD }

    private suspend inline fun <reified T> fetchOptionalList(url: String): List<T> = client.get(url, Fetch.XHR, ensureSuccess = false).use { response ->
        if (response.isSuccessful) response.parseAs() else emptyList()
    }

    private suspend fun retry(url: String): Response {
        var code = 0
        repeat(3) { attempt ->
            val response = client.get(url, Fetch.XHR, ensureSuccess = false)
            if (response.isSuccessful) return response
            code = response.code
            response.close()
            if (code !in 500..599) throw HttpException(code)
            if (attempt < 2) delay((1L shl attempt).seconds)
        }
        throw HttpException(code)
    }

    private fun alert(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = "$baseApiUrl${chapter.url}"

        if (chapter.url.endsWith("/fancards")) {
            val fancards = client.get(url, Fetch.XHR).parseAs<List<KemonoFancardDto>>()
                .filter { it.isValidImage }
            return fancards.mapIndexed { i, fancard ->
                Page(i, imageUrl = fancard.thumbnailUrl(imgUrl))
            }
        }

        val postData = fetchPost(chapter.url)
        val fallbackToThumbnail = preferences.getBoolean(FALLBACK_LOW_RES_IMG, true)
        val imageUrls = postData.images.map { it.imageUrl(imgUrl, postData.hasFull, false) }
        val imagePreviewUrls = postData.previews.map { it.imageUrl(imgUrl, postData.hasFull, fallbackToThumbnail) }
        val hasArchives = postData.archives.any { it.dataUrl != null }

        return when (currentType) {
            "auto" -> if (imageUrls.isEmpty()) {
                fetchArchiveImageUrls(postData).ifEmpty {
                    if (hasArchives) alert("Couldn't load archive, trying previews")
                    imagePreviewUrls
                }
            } else {
                withTimeoutOrNull(6.seconds) { fetchArchiveImageUrls(postData) }
                    ?.takeIf { it.size > imageUrls.size } ?: imageUrls
            }
            "auto_image" -> imageUrls.ifEmpty {
                if (!hasArchives) return@ifEmpty imagePreviewUrls
                alert("No full images found, trying archive")

                fetchArchiveImageUrls(postData).ifEmpty {
                    alert("Couldn't load archive, trying previews")
                    imagePreviewUrls
                }
            }
            "auto_archive" -> fetchArchiveImageUrls(postData).ifEmpty {
                if (hasArchives) alert("Couldn't load archive, trying post images")
                imageUrls.ifEmpty { imagePreviewUrls }
            }
            "images" -> imageUrls + imagePreviewUrls
            "archives" -> fetchArchiveImageUrls(postData)
            else -> imageUrls + imagePreviewUrls + fetchArchiveImageUrls(postData)
        }.mapIndexed { i, imageUrl -> Page(i, imageUrl = imageUrl) }
    }

    private suspend fun fetchArchiveImageUrls(post: KemonoPostDto): List<String> = coroutineScope {
        post.archives.filter { it.dataUrl != null }.map {
            async {
                val ext = it.name?.takeIf(String::isArchive)?.ext() ?: it.path.ext()
                when (ext) {
                    "zip", "cbz", "epub" -> fetchZipImageUrls(it)
                    "rar", "cbr" -> fetchRarImageUrls(it)
                    "7z", "cb7" -> fetch7zImageUrls(it)
                    else -> emptyList()
                }
            }
        }.awaitAll().flatten()
    }

    private class CachedRarFile(
        val filename: String,
        val headerPos: Long,
        val fetchStartPos: Long,
        val endPosInclusive: Long,
        val solidGroup: Int,
        val chainEntry: RarChainEntry,
    )

    private class IndexedRar(
        val resolvedUrl: String,
        val imageEntries: List<CachedRarFile>,
        val imageHeaderPositions: Set<Long>,
        private val byHeaderPos: Map<Long, CachedRarFile>,
        private val solidGroups: Map<Int, List<CachedRarFile>>,
        private val solidGroupEndByGroup: Map<Int, Long>,
    ) {
        fun buildRequest(headerPos: Long): RarImageRequest {
            val entry = byHeaderPos[headerPos]
                ?: throw IOException("RAR entry not found at headerPos=$headerPos")
            val chain = if (entry.fetchStartPos == entry.headerPos) {
                listOf(entry.chainEntry)
            } else {
                solidGroups[entry.solidGroup].orEmpty()
                    .filter {
                        it.headerPos == entry.headerPos ||
                            it.headerPos in entry.fetchStartPos until entry.headerPos
                    }
                    .map { it.chainEntry }
            }

            return RarImageRequest(
                url = resolvedUrl,
                name = entry.filename,
                endPosInclusive = entry.endPosInclusive,
                solidEndPosInclusive = solidGroupEndByGroup[entry.solidGroup] ?: entry.endPosInclusive,
                chain = chain,
            )
        }
    }

    private fun getOrIndexRar(archiveUrl: String, cancelSignal: CancelSignal): IndexedRar {
        rarIndexCache.get(archiveUrl)?.let { return it }

        val lock = rarIndexLocks.computeIfAbsent(archiveUrl) { Any() }
        synchronized(lock) {
            rarIndexCache.get(archiveUrl)?.let { return it }
            try {
                val indexed = indexRarArchive(archiveUrl, cancelSignal)
                rarIndexCache.put(archiveUrl, indexed)
                return indexed
            } finally {
                rarIndexLocks.remove(archiveUrl, lock)
            }
        }
    }

    private fun indexRarArchive(archiveUrl: String, cancelSignal: CancelSignal): IndexedRar {
        val seeker = OkHttpRangeSeeker.create(
            url = archiveUrl,
            client = client,
            headers = headers,
            readAheadBytes = 2 * 1024,
            cancelSignal = cancelSignal,
        )

        val allFiles = seeker.use {
            indexRemoteRar(it).entries.filter { entry -> !entry.isDir && !entry.isRedir }
        }

        val cachedFiles = allFiles.map { entry ->
            CachedRarFile(
                filename = entry.filename,
                headerPos = entry.headerPos,
                fetchStartPos = entry.fetchStartPos,
                endPosInclusive = entry.endPosInclusive,
                solidGroup = entry.solidGroup,
                chainEntry = RarChainEntry(
                    headerPos = entry.headerPos,
                    payloadPos = entry.payloadPos,
                    packedSize = entry.packedSize,
                    unpackSize = entry.unpackSize,
                    format = entry.format,
                    unpackVersion = entry.unpackVersion,
                    method = entry.method,
                    dictSize = entry.dictSize,
                    isSolid = entry.isSolid,
                    dataCrc32 = entry.dataCrc32,
                    encryption = entry.encryption,
                ),
            )
        }

        val imageEntries = cachedFiles
            .filter {
                !it.filename.startsWith("__MACOSX/") &&
                    !it.filename.startsWith("__MACOSX\\") &&
                    it.filename.isImageFile()
            }
            .sortedWith(compareBy(naturalComparator(true)) { it.filename })

        val solidGroupEndByGroup = cachedFiles
            .filter { it.solidGroup > 0 }
            .groupBy { it.solidGroup }
            .mapValues { (_, group) -> group.maxOf { it.endPosInclusive } }

        return IndexedRar(
            resolvedUrl = seeker.url,
            imageEntries = imageEntries,
            imageHeaderPositions = imageEntries.mapTo(HashSet()) { it.headerPos },
            byHeaderPos = cachedFiles.associateBy { it.headerPos },
            solidGroups = cachedFiles.groupBy { it.solidGroup },
            solidGroupEndByGroup = solidGroupEndByGroup,
        )
    }

    private fun createUrl(
        type: String,
        vararg params: Pair<String, Any?>,
        fragment: String? = null,
    ): String = HttpUrl.Builder()
        .scheme("https")
        .host("127.0.0.1")
        .addPathSegment(type)
        .apply {
            params.forEach { (key, value) ->
                if (value != null) addQueryParameter(key, value.toString())
            }
            if (fragment != null) fragment(fragment)
        }
        .build()
        .toString()

    private suspend fun fetchRarImageUrls(rar: KemonoFileDto): List<String> = withContext(Dispatchers.IO) {
        val url = rar.dataUrl ?: return@withContext emptyList()
        val cancelSignal = CancelSignal()
        val completionHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) cancelSignal.cancel()
        }

        try {
            val indexed = getOrIndexRar(url, cancelSignal)

            indexed.imageEntries.map {
                createUrl("rar", "u" to url, "p" to it.headerPos, "n" to (rar.name ?: rar.path)?.substringBeforeLast("."))
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            completionHandle?.dispose()
        }
    }

    private class IndexedSevenZip(
        val index: SevenZipIndex,
        val imageEntries: List<SevenZipEntry>,
        val imageEntryIndices: Set<Int>,
        val byEntryIndex: Map<Int, SevenZipEntry>,
    )

    private fun getOrIndex7z(archiveUrl: String, cancelSignal: SevenZipCancelSignal): IndexedSevenZip {
        sevenZipIndexCache.get(archiveUrl)?.let { return it }

        val lock = sevenZipIndexLocks.computeIfAbsent(archiveUrl) { Any() }
        synchronized(lock) {
            sevenZipIndexCache.get(archiveUrl)?.let { return it }
            try {
                val indexed = index7zArchive(archiveUrl, cancelSignal)
                sevenZipIndexCache.put(archiveUrl, indexed)
                return indexed
            } finally {
                sevenZipIndexLocks.remove(archiveUrl, lock)
            }
        }
    }

    private suspend fun fetch7zImageUrls(archive: KemonoFileDto): List<String> = withContext(Dispatchers.IO) {
        val url = archive.dataUrl ?: return@withContext emptyList()
        val cancelSignal = SevenZipCancelSignal()
        val completionHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) cancelSignal.cancel()
        }

        try {
            val indexed = getOrIndex7z(url, cancelSignal)

            indexed.imageEntries.map {
                createUrl("7z", "u" to url, "i" to it.entryIndex, "n" to (archive.name ?: archive.path)?.substringBeforeLast("."))
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            completionHandle?.dispose()
        }
    }

    private fun index7zArchive(archiveUrl: String, cancelSignal: SevenZipCancelSignal): IndexedSevenZip {
        val seeker = SevenZipRangeSeeker.create(
            rawUrl = archiveUrl,
            client = client,
            headers = headers,
            readAheadBytes = 16 * 1024,
            cancelSignal = cancelSignal,
        )
        val index = indexRemote7z(seeker)
        val imageEntries = index.entries
            .filter {
                !it.isDir &&
                    !it.isAnti &&
                    !it.filename.startsWith("__MACOSX/") &&
                    it.filename.isImageFile()
            }
            .sortedWith(compareBy(naturalComparator(true)) { it.filename })

        return IndexedSevenZip(
            index = index,
            imageEntries = imageEntries,
            imageEntryIndices = imageEntries.mapTo(HashSet()) { it.entryIndex },
            byEntryIndex = imageEntries.associateBy { it.entryIndex },
        )
    }

    private suspend fun fetchZipImageUrls(zip: KemonoFileDto): List<String> {
        val url = zip.dataUrl ?: return emptyList()
        val directory = try {
            client.zipDirectory(url, headers)
        } catch (_: Exception) {
            return emptyList()
        }

        return directory.entries
            .filter { !it.name.startsWith("__MACOSX/") && it.name.isImageFile() }
            .sortedWith(compareBy(naturalComparator(true)) { it.name })
            .map { entry ->
                val page = ImageRequest(
                    url = url,
                    name = entry.name,
                    offset = entry.localHeaderOffset,
                    compressedSize = entry.compressedSize,
                    method = entry.method,
                    localHeaderAllowance = entry.localHeaderAllowance,
                ).toJsonString()

                createUrl("zip", fragment = page)
            }
    }

    private fun naturalComparator(ignoreCase: Boolean = false): Comparator<CharSequence> = Comparator { s1, s2 ->
        val len1 = s1.length
        val len2 = s2.length
        var i1 = 0
        var i2 = 0

        while (i1 < len1 && i2 < len2) {
            val c1 = s1[i1++]
            val c2 = s2[i2++]
            val d1 = c1 in '0'..'9'
            val d2 = c2 in '0'..'9'

            when {
                d1 && !d2 -> return@Comparator -1
                !d1 && d2 -> return@Comparator 1
                !d1 && !d2 -> {
                    val cmp = if (ignoreCase) {
                        c1.lowercaseChar().compareTo(c2.lowercaseChar())
                    } else {
                        c1.compareTo(c2)
                    }
                    if (cmp != 0) return@Comparator cmp
                }
                else -> {
                    var nz1 = i1 - 1
                    while (i1 < len1 && s1[i1] in '0'..'9') i1++
                    while (nz1 < i1 && s1[nz1] == '0') nz1++

                    var nz2 = i2 - 1
                    while (i2 < len2 && s2[i2] in '0'..'9') i2++
                    while (nz2 < i2 && s2[nz2] == '0') nz2++

                    val lenCmp = (i1 - nz1).compareTo(i2 - nz2)
                    if (lenCmp != 0) return@Comparator lenCmp

                    var p1 = nz1
                    var p2 = nz2
                    while (p1 < i1) {
                        val cmp = s1[p1++].compareTo(s2[p2++])
                        if (cmp != 0) return@Comparator cmp
                    }
                }
            }
        }

        when {
            i1 < len1 -> 1
            i2 < len2 -> -1
            else -> s1.toString().compareTo(s2.toString(), ignoreCase)
        }
    }

    private fun resolveArchiveDisplayName(archiveUrl: String, explicitName: String?): String? {
        explicitName?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val httpUrl = archiveUrl.toHttpUrlOrNull() ?: return null
        return httpUrl.queryParameter("f")?.takeIf { it.isNotBlank() }
            ?: httpUrl.fragment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    private fun zipInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.toString().startsWith("https://127.0.0.1/zip")) {
            return chain.proceed(request)
        }

        val data = request.url.fragment?.parseAs<ImageRequest>() ?: return chain.proceed(request)

        val range = dataRange(data.offset, data.compressedSize, data.localHeaderAllowance)
        val rangeRequest = request.newBuilder()
            .url(data.url)
            .range(range)
            .build()
        val response = chain.proceed(rangeRequest)

        if (!response.isSuccessful) return response
        if (response.code == 200 && data.offset > 0L) {
            response.close()
            throw IOException("Server ignored Range header (HTTP 200 instead of 206)")
        }

        return try {
            val image = readEntry(response.rangeSource(), data.compressedSize, data.method).buffer()
            val type = data.name.substringAfterLast('.').lowercase().let { if (it == "jpg") "jpeg" else it }

            response.newBuilder()
                .removeHeader("Content-Range")
                .removeHeader("Content-Length")
                .code(200)
                .message("OK")
                .protocol(Protocol.HTTP_1_1)
                .body(image.asResponseBody("image/$type".toMediaType()))
                .build()
        } catch (e: Throwable) {
            response.close()
            if (e is Error) throw e
            throw IOException("Failed to extract ZIP")
        }
    }

    private fun rarInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.toString().startsWith("https://127.0.0.1/rar")) {
            return chain.proceed(request)
        }

        val archiveUrl = request.url.queryParameter("u") ?: return chain.proceed(request)
        val headerPos = request.url.queryParameter("p")?.toLongOrNull() ?: return chain.proceed(request)
        val archiveName = resolveArchiveDisplayName(archiveUrl, request.url.queryParameter("n"))

        return try {
            val cancelSignal = CancelSignal { chain.call().isCanceled() }
            val indexed = getOrIndexRar(archiveUrl, cancelSignal)
            val data = indexed.buildRequest(headerPos)
            val type = data.name.ext().let { if (it == "jpg" || it.isEmpty()) "jpeg" else it }

            if (data.chain.size > 1) {
                val fallbackEndPos = data.chain.last().let { it.payloadPos + it.packedSize - 1L }
                val pool = if (preferences.getBoolean(CACHE_SOLID_ARCHIVE_PREF, true)) {
                    rarSolidSessions
                } else {
                    rarMemorySolidSessions
                }
                val image = pool.extract(
                    req = data,
                    shouldCacheEntry = { it.headerPos in indexed.imageHeaderPositions },
                    cancelSignal = cancelSignal,
                    archiveName = archiveName,
                ) { startPos, attemptCancelSignal ->
                    val endPos = maxOf(
                        startPos,
                        if (data.solidEndPosInclusive >= startPos) data.solidEndPosInclusive else fallbackEndPos,
                    )
                    val streamRequest = request.newBuilder()
                        .url(data.url)
                        .range(startPos..endPos)
                        .header("Accept-Encoding", "identity")
                        .cacheControl(NO_STORE_CACHE_CONTROL)
                        .build()
                    val call = client.newCall(streamRequest)
                    attemptCancelSignal.attach(call)
                    try {
                        call.execute()
                    } finally {
                        attemptCancelSignal.detach(call)
                    }
                }

                return Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Length", image.size.toString())
                    .body(image.asResponseBody("image/$type".toMediaType()))
                    .build()
            }

            val rangeStart = data.chain.firstOrNull()?.payloadPos ?: 0L
            val rangeRequest = request.newBuilder()
                .url(data.url)
                .range(rangeStart..maxOf(rangeStart, data.endPosInclusive))
                .header("Accept-Encoding", "identity")
                .cacheControl(NO_STORE_CACHE_CONTROL)
                .build()
            val response = chain.proceed(rangeRequest)
            if (!response.isSuccessful) return response
            if (response.code == 200 && rangeStart > 0L) {
                response.close()
                throw IOException("Server ignored Range header (HTTP 200 instead of 206)")
            }

            val image = response.body.use { body ->
                extractEntry(
                    source = body.source(),
                    streamStartPos = rangeStart,
                    req = data,
                    cancelSignal = cancelSignal,
                )
            }

            response.newBuilder()
                .removeHeader("Content-Range")
                .removeHeader("Content-Encoding")
                .removeHeader("Content-Length")
                .code(200)
                .message("OK")
                .protocol(Protocol.HTTP_1_1)
                .body(image.asResponseBody("image/$type".toMediaType()))
                .build()
        } catch (e: Exception) {
            throw IOException("Failed to extract RAR: ${e.message}", e)
        }
    }

    private fun sevenZipInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.toString().startsWith("https://127.0.0.1/7z")) {
            return chain.proceed(request)
        }

        val archiveUrl = request.url.queryParameter("u") ?: return chain.proceed(request)
        val entryIndex = request.url.queryParameter("i")?.toIntOrNull() ?: return chain.proceed(request)
        val archiveName = resolveArchiveDisplayName(archiveUrl, request.url.queryParameter("n"))

        return try {
            val cancelSignal = SevenZipCancelSignal { chain.call().isCanceled() }

            val indexed = getOrIndex7z(archiveUrl, cancelSignal)
            val entry = indexed.byEntryIndex[entryIndex]
                ?: throw IOException("7z entry not found at entryIndex=$entryIndex")
            val type = entry.filename.ext().let { if (it == "jpg" || it.isEmpty()) "jpeg" else it }

            val image = if (entry.isSolid) {
                val pool = if (preferences.getBoolean(CACHE_SOLID_ARCHIVE_PREF, true)) {
                    sevenZipSolidSessions
                } else {
                    sevenZipMemorySolidSessions
                }
                pool.extract(
                    index = indexed.index,
                    entry = entry,
                    shouldCacheSubstream = { it.entryIndex in indexed.imageEntryIndices },
                    client = client,
                    headers = headers,
                    cancelSignal = cancelSignal,
                    archiveName = archiveName,
                )
            } else {
                extractNonSolid7zEntry(
                    index = indexed.index,
                    entry = entry,
                    client = client,
                    headers = headers,
                    cancelSignal = cancelSignal,
                )
            }

            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Length", image.size.toString())
                .body(image.toResponseBody("image/$type".toMediaType()))
                .build()
        } catch (e: Exception) {
            throw IOException("Failed to extract 7z: ${e.message}", e)
        }
    }

    override fun getImageRequest(page: Page): Request {
        val request = super.getImageRequest(page)
        // Page images are cached by the app; keep them out of OkHttp's cache so they don't evict /creators
        val builder = request.newBuilder().cacheControl(NO_STORE_CACHE_CONTROL)
        if (preferences.getBoolean(USE_LOW_RES_IMG, false)) {
            request.url.toThumbnailUrl()?.let { builder.url(it) }
        }
        return builder.build()
    }

    override fun getFilterList(data: JsonElement?): FilterList = getDefaultFilterList(getTypes)

    private fun getSize(size: Long): String {
        val kb = 1000.0
        val mb = kb * 1000.0
        val gb = mb * 1000.0

        return when {
            size >= gb -> "${"%.2f".format(size / gb)} GB"
            size >= mb -> "${"%.2f".format(size / mb)} MB"
            size >= kb -> "${"%.2f".format(size / kb)} KB"
            else -> "$size B"
        }
    }

    private fun preferenceCategory(screen: PreferenceScreen, title: String? = null) {
        runCatching {
            (
                Class.forName("androidx.preference.PreferenceCategory")
                    .getConstructor(Context::class.java)
                    .newInstance(screen.context) as Preference
                ).also {
                it.title = title
                screen.addPreference(it)
            }
        }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = POST_PAGES_PREF
            title = "Maximum posts to load"
            summary = "Loading more posts costs more time and network traffic.\nCurrently: %s"
            entryValues = Array(POST_PAGES_MAX) { (it + 1).toString() }
            entries = Array(POST_PAGES_MAX) { "${(it + 1)} pages (${(it + 1) * PAGE_POST_LIMIT} posts)" }
            setDefaultValue(POST_PAGES_DEFAULT)
        }.let(screen::addPreference)

        ListPreference(screen.context).apply {
            key = POST_DATE_PREF
            title = "Preferred Post Date"
            summary = "Choose which date to use for chapters.\nCurrently: %s"
            entries = arrayOf("Added Date", "Published Date", "Edited Date")
            entryValues = arrayOf(POST_DATE_ADDED, POST_DATE_PUBLISHED, POST_DATE_EDITED)
            setDefaultValue(POST_DATE_PUBLISHED)
        }.let(screen::addPreference)

        if (hasFancards) {
            SwitchPreferenceCompat(screen.context).apply {
                key = SHOW_FANCARDS_PREF
                title = "Include Fanbox Fancards"
                summary = "Add a Fancards chapter for Pixiv Fanbox creators."
                setDefaultValue(false)
            }.let(screen::addPreference)
        }

        preferenceCategory(screen, "Images")
        ListPreference(screen.context).apply {
            key = INCLUDE_TYPE
            title = "Content loading mode"
            summary = "%s"
            entries = arrayOf(
                "Automatic (Whichever has more images)",
                "Archives first (Fallback to images)",
                "Images first (Use archive if preview only)",
                "Archives only (Usually higher quality)",
                "Images only (Including previews)",
                "Everything (Images + Archives)",
            )
            entryValues = arrayOf("auto", "auto_archive", "auto_image", "archives", "images", "all")
            setDefaultValue("auto")
            setOnPreferenceChangeListener { _, newValue ->
                if (newValue != value) {
                    Toast.makeText(
                        screen.context,
                        "Please clear chapter cache or wait an hour to reload pages.",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                true
            }
        }.let(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = USE_LOW_RES_IMG
            title = "Use low resolution images"
            summary = "Reduce load time significantly by loading thumbnails instead of full-resolution images."
            setDefaultValue(false)
        }.let(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = FALLBACK_LOW_RES_IMG
            title = "Fallback to low resolution images"
            summary =
                "If a full size image fails to load, automatically try loading the low resolution thumbnail instead."
            setDefaultValue(true)
        }.let(screen::addPreference)

        lateinit var manageSolidCachePref: MultiSelectListPreference
        fun refreshSolidCachePref() {
            val items = buildList {
                sevenZipSolidSessions.listCachedEntries().forEach { entry ->
                    val sizeText = if (entry.totalBytes > 0L) {
                        "${getSize(entry.cachedBytes)} / ${getSize(entry.totalBytes)}"
                    } else {
                        getSize(entry.cachedBytes)
                    }
                    add(
                        entry.lastTouchedMs to Triple(
                            "7z:${entry.key}",
                            "${entry.name} ($sizeText)",
                            entry.cachedBytes,
                        ),
                    )
                }
                rarSolidSessions.listCachedEntries().forEach { entry ->
                    val sizeText = if (entry.totalBytes > 0L) {
                        "${getSize(entry.cachedBytes)} / ${getSize(entry.totalBytes)}"
                    } else {
                        getSize(entry.cachedBytes)
                    }
                    add(
                        entry.lastTouchedMs to Triple(
                            "rar:${entry.key}",
                            "${entry.name} ($sizeText)",
                            entry.cachedBytes,
                        ),
                    )
                }
            }.sortedByDescending { it.first }
                .map { it.second }

            manageSolidCachePref.entries = items.map { it.second }.toTypedArray()
            manageSolidCachePref.entryValues = items.map { it.first }.toTypedArray()
            manageSolidCachePref.values = emptySet()

            if (items.isEmpty()) {
                manageSolidCachePref.setEnabled(false)
                manageSolidCachePref.summary = "No cached archives"
            } else {
                manageSolidCachePref.setEnabled(true)
                val totalUsed = items.sumOf { it.third }
                manageSolidCachePref.summary =
                    "${items.size} cached archive(s) (${getSize(totalUsed)} used). Tap to select and delete."
            }
        }

        preferenceCategory(screen, "Solid Archives")
        EditTextPreference(screen.context).apply {
            summary = "7z and (some) RAR archives are usually \"solid\", meaning pages are slower to load because you can't jump straight to later pages. \n" +
                "If you skip pages, it still has to load all the images before that page first, which uses a lot of data. \n" +
                "When re-opening a chapter after some time, if caching is not enabled, the extension will have to redo downloads. \n" +
                "Enabling archive cache saves your progress so you won't have to re-download when you reopen the chapter."
            setEnabled(false)
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = CACHE_SOLID_ARCHIVE_PREF
            title = "Cache solid archives on disk"
            summary =
                "Saves data by caching downloaded parts of solid archives on disk. Turn off to save storage space."
            setDefaultValue(true)
            setOnPreferenceChangeListener { _, newValue ->
                if (newValue == false) {
                    sevenZipSolidSessions.clearDiskCache()
                    sevenZipSolidCacheDir.deleteRecursively()
                    rarSolidSessions.clearDiskCache()
                    rarSolidCacheDir.deleteRecursively()
                    refreshSolidCachePref()
                }
                true
            }
        }.let(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = CACHE_SOLID_ARCHIVE_SIZE_PREF
            title = "Solid archive cache limit per extension (MB)"
            dialogTitle = "Max cache per extension (MB)"
            dialogMessage =
                "Maximum total disk space used to cache solid archive streams (7z, RAR) for this extension before older entries are evicted.\n\nDefault: 400 MB. Enter 0 for unlimited."
            setDefaultValue(CACHE_SOLID_ARCHIVE_SIZE_DEFAULT)

            fun formatSummary(raw: String?): String {
                val mb = raw?.trim()?.toLongOrNull() ?: 400L
                val current = if (mb == 0L) "Unlimited" else "$mb MB (0 = unlimited)"
                return "Total disk space cached solid archives can use in this extension.\nCurrently: $current"
            }

            summary = formatSummary(
                preferences.getString(CACHE_SOLID_ARCHIVE_SIZE_PREF, CACHE_SOLID_ARCHIVE_SIZE_DEFAULT),
            )

            setOnBindEditTextListener { editText ->
                editText.inputType = InputType.TYPE_CLASS_NUMBER
                editText.hint = "400"
                editText.setSelection(editText.text.length)
            }

            setOnPreferenceChangeListener { _, newValue ->
                val trimmed = (newValue as? String)?.trim().orEmpty()
                val parsedMb = trimmed.toLongOrNull()
                if (parsedMb == null || parsedMb < 0L) {
                    Toast.makeText(
                        screen.context,
                        "Please enter a valid number (0 or greater).",
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@setOnPreferenceChangeListener false
                }
                summary = formatSummary(trimmed)

                val maxCacheBytes = parseSolidDiskCacheBytes(trimmed)
                sevenZipSolidSessions.setMaxDiskCacheBytes(maxCacheBytes)
                rarSolidSessions.setMaxDiskCacheBytes(maxCacheBytes)
                true
            }
        }.let(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = CACHE_SOLID_ARCHIVE_FILE_SIZE_PREF
            title = "Solid archive cache limit per archive (MB)"
            dialogTitle = "Max cache per archive (MB)"
            dialogMessage =
                "Maximum disk space a single solid archive (7z, RAR) can use, preventing one large archive from evicting everything else.\n\nDefault: 400 MB. Enter 0 for unlimited."
            setDefaultValue(CACHE_SOLID_ARCHIVE_FILE_SIZE_DEFAULT)

            fun formatSummary(raw: String?): String {
                val mb = raw?.trim()?.toLongOrNull() ?: 400L
                val current = if (mb == 0L) "Unlimited" else "$mb MB (0 = unlimited)"
                return "Maximum disk space a single cached solid archive can use.\nCurrently: $current"
            }

            summary = formatSummary(
                preferences.getString(
                    CACHE_SOLID_ARCHIVE_FILE_SIZE_PREF,
                    CACHE_SOLID_ARCHIVE_FILE_SIZE_DEFAULT,
                ),
            )

            setOnBindEditTextListener { editText ->
                editText.inputType = InputType.TYPE_CLASS_NUMBER
                editText.hint = "400"
                editText.setSelection(editText.text.length)
            }

            setOnPreferenceChangeListener { _, newValue ->
                val trimmed = (newValue as? String)?.trim().orEmpty()
                val parsedMb = trimmed.toLongOrNull()
                if (parsedMb == null || parsedMb < 0L) {
                    Toast.makeText(
                        screen.context,
                        "Please enter a valid number (0 or greater).",
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@setOnPreferenceChangeListener false
                }
                summary = formatSummary(trimmed)

                val maxArchiveBytes = parseSolidDiskCacheBytes(trimmed)
                sevenZipSolidSessions.setMaxArchiveDiskCacheBytes(maxArchiveBytes)
                rarSolidSessions.setMaxArchiveDiskCacheBytes(maxArchiveBytes)
                true
            }
        }.let(screen::addPreference)

        manageSolidCachePref = MultiSelectListPreference(screen.context).apply {
            key = MANAGE_SOLID_ARCHIVE_CACHE_PREF
            title = "Manage cached solid archives"
            dialogTitle = "Select to delete"
            entries = emptyArray()
            entryValues = emptyArray()
            setDefaultValue(emptySet<String>())

            setOnPreferenceChangeListener { _, newValue ->
                val selected = (newValue as? Set<*>)?.filterIsInstance<String>().orEmpty()
                if (selected.isEmpty()) return@setOnPreferenceChangeListener false

                val sevenZipKeys = selected
                    .filter { it.startsWith("7z:") }
                    .mapTo(HashSet()) { it.removePrefix("7z:") }
                val rarKeys = selected
                    .filter { it.startsWith("rar:") }
                    .mapTo(HashSet()) { it.removePrefix("rar:") }

                val deletedCount =
                    sevenZipSolidSessions.deleteCachedEntries(sevenZipKeys) +
                        rarSolidSessions.deleteCachedEntries(rarKeys)

                refreshSolidCachePref()

                val msg = if (deletedCount < selected.size) {
                    "Deleted $deletedCount archive(s) (${selected.size - deletedCount} currently in use)"
                } else {
                    "Deleted $deletedCount cached archive(s)"
                }
                Toast.makeText(screen.context, msg, Toast.LENGTH_SHORT).show()
                false
            }
        }.also(screen::addPreference)

        refreshSolidCachePref()
    }

    companion object {
        private const val DISCORD = "discord"
        internal val NO_STORE_CACHE_CONTROL = CacheControl.Builder().noStore().build()

        private const val MAX_429_RETRIES = 6
        private const val MAX_INTERVAL_MS = 4_000L
        private const val IDLE_RESET_MS = 60_000L

        private const val PAGE_POST_LIMIT = 50
        private const val PAGE_CREATORS_LIMIT = 50
        const val PROMPT = "You can change how many posts to load in the extension preferences."

        private const val POST_PAGES_PREF = "POST_PAGES"
        private const val POST_PAGES_DEFAULT = "1"
        private const val POST_PAGES_MAX = 200

        private const val FETCHED_PAGES_MEMO = "fetchedPages"
        private const val FETCHED_DATE_MEMO = "fetchedDatePref"

        private const val FETCHED_ARCHIVES_MEMO = "fetchedArchives"
        private const val FETCHED_IMAGES_MEMO = "fetchedImages"

        private const val INCLUDE_TYPE = "INCLUDE_TYPE"

        private const val USE_LOW_RES_IMG = "USE_LOW_RES_IMG"
        private const val FALLBACK_LOW_RES_IMG = "FALLBACK_LOW_RES_IMG"
        private const val SHOW_FANCARDS_PREF = "SHOW_FANCARDS"

        private const val CACHE_SOLID_ARCHIVE_PREF = "CACHE_SOLID_ARCHIVE"
        private const val CACHE_SOLID_ARCHIVE_SIZE_PREF = "CACHE_SOLID_ARCHIVE_SIZE_MB"
        private const val CACHE_SOLID_ARCHIVE_SIZE_DEFAULT = "400"
        private const val CACHE_SOLID_ARCHIVE_FILE_SIZE_PREF = "CACHE_SOLID_ARCHIVE_FILE_SIZE_MB"
        private const val CACHE_SOLID_ARCHIVE_FILE_SIZE_DEFAULT = "400"
        private const val MANAGE_SOLID_ARCHIVE_CACHE_PREF = "MANAGE_SOLID_ARCHIVE_CACHE"

        private const val POST_DATE_PREF = "POST_DATE_PREF"
        const val POST_DATE_ADDED = "added"
        const val POST_DATE_PUBLISHED = "published"
        const val POST_DATE_EDITED = "edited"
    }
}
