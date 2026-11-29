package eu.kanade.tachiyomi.extension.en.comix

import android.content.SharedPreferences
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.lib.cronet.cronet
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.TURNSTILE_AREA
import keiyoushi.utils.booleanOrNull
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.int
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebViewBlocking
import keiyoushi.utils.string
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@Source
abstract class Comix :
    KeiSource(),
    ConfigurableSource {

    private val preferences: SharedPreferences by getPreferencesLazy {
        edit().apply { REMOVED_PREFS.forEach(::remove) }.apply()
    }

    private val tagIdCache = object : LinkedHashMap<String, List<String>>(
        TAG_ID_CACHE_SIZE,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) = size > TAG_ID_CACHE_SIZE
    }

    private val siteKeys = SiteKeys({ baseUrl }) { url, fetch -> client.get(url, fetch).body.string() }

    private val checkLock = Any()
    private val checkPasses = AtomicInteger()
    private var checkFailedAt: TimeMark? = null

    // Cloudflare's check is passed by siteCheck
    override fun OkHttpClient.Builder.configureClient() = apply {
        interceptors().removeAll { it.javaClass.simpleName == "CloudflareInterceptor" }
    }.addInterceptor(::siteCheck)
        .addInterceptor(::altHostFallback)
        .rateLimit(2) { it.host == baseUrlHost && it.pathSegments.first() !in STATIC_PATHS }
        .rateLimit(2) { it.altHosts().isNotEmpty() }
        .rateLimit(5)
        .cronet()

    private val baseUrlHost get() = baseUrl.toHttpUrl().host

    private val apiUrl get() = "$baseUrl/api/v1".toHttpUrl()

    private class RequestPacer(private val minGapMs: Long, private val maxGapMs: Long) {
        private var next = TimeSource.Monotonic.markNow()

        suspend fun waitForSlot() {
            val wait = synchronized(this) {
                val start = maxOf(TimeSource.Monotonic.markNow(), next)
                next = start + Random.nextLong(minGapMs, maxGapMs).milliseconds
                -start.elapsedNow()
            }
            if (wait.isPositive()) delay(wait)
        }
    }

    private fun hasSitePass() = client.cookieJar.loadForRequest(apiUrl).any { it.name == WAF_PASS_COOKIE }

    private fun altHostFallback(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val altHosts = request.url.altHosts()
        if (altHosts.isEmpty()) return chain.proceed(request)

        val urls = listOf(request.url) + altHosts.mapIndexed { i, host ->
            request.url.newBuilder()
                .host(host)
                .setQueryParameter("r", (i + 1).toString())
                .build()
        }
        var failed: Response? = null
        var error: IOException? = null
        for (url in urls) {
            failed?.close()
            try {
                val response = chain.proceed(request.newBuilder().url(url).build())
                if (response.isSuccessful) return response
                failed = response
            } catch (e: IOException) {
                if (chain.call().isCanceled()) throw e
                error = e
            }
        }
        return failed ?: throw error!!
    }

    private fun HttpUrl.altHosts(): List<String> = fragment
        ?.takeIf { it.startsWith(ALT_HOSTS_FRAGMENT) }
        ?.removePrefix(ALT_HOSTS_FRAGMENT)
        ?.split(',')
        .orEmpty()

    private val apiHeaders
        get() = headersBuilder()
            .set("Accept", "application/json")
            .set("X-Requested-With", "XMLHttpRequest")
            .set("X-Rt", "0")
            .build()

    private suspend inline fun <reified T> readApi(url: HttpUrl, from: String): T {
        val (response, key) = callApi(url, from)
        val encrypted = response.header("x-enc") == ENCRYPTED_BODY_VERSION
        return response.parseAs<T> { text ->
            if (encrypted) key.decrypt(text.parseAs<EncryptedBody>().e) else text
        }
    }

    private suspend fun callApi(url: HttpUrl, from: String, retried: Boolean = false): Pair<Response, SiteKey> {
        val key = siteKeys.current()
        val signed = url.newBuilder().addQueryParameter("_", key.sign(url)).build()
        val response = client.get(signed, apiHeaders, Fetch.XHR.from(from), ensureSuccess = false)
        if (response.isSuccessful) {
            siteKeys.noteBuild(response.header("x-build-id"))
            return response to key
        }
        val refusal = response.use {
            if (it.body.contentType()?.subtype == "json") it.parseAs<ApiRefusal>() else null
        }
        when {
            refusal?.code?.content in KEY_REFUSALS && !retried -> {
                siteKeys.onKeyRetired()
                return callApi(url, from, retried = true)
            }
            response.code == 502 && !retried -> {
                delay(BAD_GATEWAY_RETRY_MS)
                return callApi(url, from, retried = true)
            }
        }
        throw HttpException(response.code)
    }

    private enum class Check { SITE, CLOUDFLARE }

    // The site's and Cloudflare's checks, each passed once, then the request again
    private fun siteCheck(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != baseUrlHost) return chain.proceed(request)
        val passed = mutableSetOf<Check>()
        while (true) {
            val passesBefore = checkPasses.get()
            val response = chain.proceed(request)
            val check = response.check() ?: return response
            response.close()
            if (!passed.add(check)) throw IOException(SITE_CHECK_ERROR)
            synchronized(checkLock) {
                // A check that just failed isn't shown again for every waiting request
                if (checkFailedAt?.let { it + CHECK_COOLDOWN }?.hasNotPassedNow() == true) throw IOException(SITE_CHECK_ERROR)
                if (checkPasses.get() == passesBefore) {
                    try {
                        when (check) {
                            Check.SITE -> passSiteCheck(chain)
                            Check.CLOUDFLARE -> passCloudflareCheck(chain.call(), request.url.takeIf { request.method == "GET" } ?: baseUrl.toHttpUrl())
                        }
                    } catch (e: IOException) {
                        checkFailedAt = TimeSource.Monotonic.markNow()
                        throw e
                    }
                    checkPasses.incrementAndGet()
                }
            }
        }
    }

    private fun Response.check(): Check? = when {
        request.url.encodedPath == WAF_CHALLENGE_PATH -> Check.SITE
        code != 403 -> null
        header("cf-mitigated") == "challenge" -> Check.CLOUDFLARE
        body.contentType()?.subtype == "json" &&
            runCatching { peekBody(64 * 1024).string().parseAs<ApiRefusal>() }.getOrNull()?.error == CAPTCHA_REQUIRED -> Check.SITE
        else -> null
    }

    // The Turnstile from the site's /@waf/challenge page, answered through /@waf/verify
    private fun passSiteCheck(chain: Interceptor.Chain) {
        val challengeUrl = baseUrl.toHttpUrl().resolve(WAF_CHALLENGE_PATH)!!
        val page = chain.proceed(Request.Builder().url(challengeUrl).headers(headers).fetch(Fetch.DOCUMENT).build()).body.string()
        val siteKey = TURNSTILE_SITE_KEY.find(page)?.groupValues?.get(1) ?: throw IOException(SITE_CHECK_ERROR)
        val token = turnstileToken(chain.call(), challengeUrl, siteKey)
        val verify = Request.Builder()
            .url(baseUrl.toHttpUrl().resolve(WAF_VERIFY_PATH)!!)
            .headers(headers)
            .post(WafVerifyRequest(token).toJsonRequestBody())
            .fetch(Fetch.XHR.from(challengeUrl.toString()))
            .build()
        val verified = chain.proceed(verify).use { it.isSuccessful && it.parseAs<WafVerifyResponse>().success }
        if (!verified) throw IOException(SITE_CHECK_ERROR)
    }

    // A Turnstile token from the widget alone, shown to the user when it wants a tap
    private fun turnstileToken(call: Call, pageUrl: HttpUrl, siteKey: String): String = try {
        runWebViewBlocking(call, CHECK_TIMEOUT) {
            val giveUpAt = TimeSource.Monotonic.markNow() + CHECK_TIMEOUT
            var wantsTap = false
            var shown = false
            webMessageBridge(TURNSTILE_BRIDGE, setOf("${pageUrl.scheme}://${pageUrl.host}")) { message ->
                when {
                    message.startsWith("token:") -> resolve(message.removePrefix("token:"))
                    message.startsWith("error:") -> reject(IOException(SITE_CHECK_ERROR))
                    message == "show" -> wantsTap = true
                }
            }
            // Out of the app it waits to pass by itself
            poll {
                if (giveUpAt.hasPassedNow()) reject(IOException(SITE_CHECK_ERROR))
                if (wantsTap && !shown) shown = showToUser(TURNSTILE_AREA)
            }
            loadData(pageUrl.toString(), turnstilePage(siteKey))
        }
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException(SITE_CHECK_ERROR, e)
    }

    private fun turnstilePage(siteKey: String) = """
        <!DOCTYPE html>
        <html>
        <head><meta name="viewport" content="width=device-width, initial-scale=1"><link rel="icon" href="data:,"></head>
        <body>
            <div id="ts"></div>
            <script>
                function onLoad() {
                    turnstile.render('#ts', {
                        sitekey: ${siteKey.toJsonString()},
                        appearance: 'interaction-only',
                        callback: token => $TURNSTILE_BRIDGE.postMessage('token:' + token),
                        'before-interactive-callback': () => $TURNSTILE_BRIDGE.postMessage('show'),
                        'error-callback': e => $TURNSTILE_BRIDGE.postMessage('error:' + e),
                        'expired-callback': () => $TURNSTILE_BRIDGE.postMessage('error:expired'),
                    });
                }
            </script>
            <script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit&onload=onLoad"></script>
        </body>
        </html>
    """.trimIndent()

    // Cloudflare's check page; no script runs in a check the user taps, which it would refuse
    private fun passCloudflareCheck(call: Call, url: HttpUrl) {
        val before = clearance(url)
        try {
            runWebViewBlocking<Unit>(call, CHECK_TIMEOUT) {
                userAgent = headers["User-Agent"]!!
                onReceivedError { request, error ->
                    if (request.isForMainFrame) reject(IOException(error.description.toString()))
                }
                val start = TimeSource.Monotonic.markNow()
                var cropped = false
                poll {
                    if (clearance(url).let { it != null && it != before }) resolve(Unit)
                    if ((start + CHECK_TIMEOUT).hasPassedNow()) reject(IOException(SITE_CHECK_ERROR))
                    // Cropped once its checkbox is up
                    if (!cropped && (start + CROP_AFTER).hasPassedNow()) cropped = showToUser(TURNSTILE_AREA)
                }
                loadUrl(url.toString())
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException(SITE_CHECK_ERROR, e)
        }
    }

    private fun clearance(url: HttpUrl) = client.cookieJar.loadForRequest(url).firstOrNull { it.name == "cf_clearance" }?.value

    private fun mangaApi(manga: SManga) = apiUrl.newBuilder()
        .addPathSegment("manga")
        .addPathSegment(manga.url.removePrefix("/").substringBefore('-'))

    override suspend fun getPopularManga(page: Int) = getBrowseList(page, "score")

    override suspend fun getLatestUpdates(page: Int) = getBrowseList(page, "chapter_updated_at")

    private suspend fun getBrowseList(page: Int, order: String): MangasPage {
        val url = apiUrl.newBuilder().apply {
            addPathSegment("manga")
            addQueryParameter("order[$order]", "desc")
            addQueryParameter("page", page.toString())
            applyPreferenceFilters()
        }.build()
        return getMangaList(url)
    }

    private suspend fun getMangaList(url: HttpUrl): MangasPage {
        val requestUrl = url.newBuilder().addQueryParameter("limit", BROWSE_PAGE_LIMIT.toString()).build()
        val result = readApi<ApiResponse<MangaItems>>(requestUrl, "/browse").result
        val mangaList = result.items.map {
            it.toBasicSManga(baseUrl.toHttpUrl())
        }
        return MangasPage(mangaList, result.meta.page < result.meta.lastPage)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val authorIds = resolveTagIdsForNames("author", filters.firstInstanceOrNull<Filters.AuthorFilter>()?.state.names())
        val artistIds = resolveTagIdsForNames("artist", filters.firstInstanceOrNull<Filters.ArtistFilter>()?.state.names())
        val (includedTags, excludedTags) = filters.firstInstanceOrNull<Filters.TagsFilter>()?.state.names()
            .partition { !it.startsWith('-') }
        val tagIds = resolveTagIdsForNames("tag", includedTags)
        val excludedTagIds = resolveTagIdsForNames("tag", excludedTags.map { it.removePrefix("-").trim() }.filter { it.isNotEmpty() })
        val hasTermSelection = filters.filterIsInstance<Filters.TermFilter>()
            .any { it.hasSelection } || tagIds.isNotEmpty() || excludedTagIds.isNotEmpty()
        val url = apiUrl.newBuilder()
            .addPathSegment("manga")
            .apply {
                filters.filterIsInstance<Filters.UriFilter>()
                    .filterNot { it is Filters.RequiresTermSelection && !hasTermSelection }
                    .forEach {
                        if (it is Filters.QueryAwareFilter) {
                            it.addToUri(this, query)
                        } else {
                            it.addToUri(this)
                        }
                    }

                authorIds.forEach { addQueryParameter("authors[]", it) }
                artistIds.forEach { addQueryParameter("artists[]", it) }
                tagIds.forEach { addQueryParameter("genres_in[]", it) }
                excludedTagIds.forEach { addQueryParameter("genres_ex[]", it) }

                if (query.isNotBlank()) {
                    addQueryParameter("keyword", query.trim())
                }

                addQueryParameter("page", page.toString())
            }.build()

        return getMangaList(url)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") !in SITE_HOSTS) return null
        if (url.pathSegments.size < 2 || url.pathSegments[0] != "title") return null

        val mangaSlug = url.pathSegments[1].takeIf { it.substringBefore("-").isNotEmpty() } ?: return null
        val manga = SManga.create().apply { this.url = "/$mangaSlug" }
        return parseMangaDetails(getMangaDetail(manga))
    }

    private fun sourceFilters() = Filters(
        contentRating = preferences.contentRating(),
        blockedGenres = preferences.blockedGenres(),
    )

    private fun HttpUrl.Builder.applyPreferenceFilters() {
        sourceFilters().getFilterList()
            .filterIsInstance<Filters.PreferenceFilter>()
            .forEach { it.addToUri(this) }
    }

    private fun String?.names(): List<String> = orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private suspend fun resolveTagIdsForNames(type: String, names: List<String>): List<String> = names.flatMap { resolveTagIds(type, it) }

    private suspend fun resolveTagIds(type: String, name: String): List<String> {
        val cacheKey = "$type\u0000${name.lowercase()}"
        synchronized(tagIdCache) { tagIdCache[cacheKey] }?.let { return it }

        val url = apiUrl.newBuilder()
            .addPathSegments("tags/search")
            .addQueryParameter("type", type)
            .addQueryParameter("q", name)
            .addQueryParameter("limit", "20")
            .build()
        val hits = client.get(url, apiHeaders, Fetch.XHR.from("/browse")).parseAs<TagSearchResponse>().result
        if (hits.isEmpty()) throw Exception("No $type named \"$name\"")
        val ids = hits.filter { it.label.equals(name, ignoreCase = true) }.ifEmpty { hits }.map { it.id.toString() }
        synchronized(tagIdCache) { tagIdCache[cacheKey] = ids }
        return ids
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        manga = { if (fetchDetails) parseMangaDetails(getMangaDetail(manga)) else manga },
        chapters = { if (fetchChapters) updateChapters(manga, chapters) else chapters },
    )

    private suspend fun updateChapters(manga: SManga, chapters: List<SChapter>): List<SChapter> {
        val deduplicateChapters = preferences.deduplicateChapters()
        val blockedGroups = preferences.blockedGroups()
        val blockedGroupsSignature = blockedGroups.sorted().joinToString(",")
        val listMemo = chapters.firstOrNull()?.memo?.takeIf { CHAPTER_LIST_DEDUPLICATED_MEMO in it } ?: manga.memo
        val fetchUntilKnown = listMemo[CHAPTER_LIST_DEDUPLICATED_MEMO]?.booleanOrNull == deduplicateChapters &&
            listMemo[CHAPTER_LIST_BLOCKED_GROUPS_MEMO]?.string == blockedGroupsSignature &&
            listMemo[CHAPTER_DATA_VERSION_MEMO]?.int == CHAPTER_DATA_VERSION
        val knownIds = if (fetchUntilKnown) chapters.mapNotNull { it.chapterId() }.toSet() else emptySet()

        val knownDates = chapters.mapNotNull { chapter ->
            chapter.chapterId()?.let { it to chapter.date_upload }?.takeIf { it.second > 0 }
        }.toMap()
        val fetched = getChapterList(manga, knownIds, refreshing = chapters.isNotEmpty()).map { it.toSChapter() }.onEach { chapter ->
            chapter.chapterId()?.let(knownDates::get)?.let { chapter.date_upload = it }
        }
        val candidates = if (fetchUntilKnown) fetched + chapters else fetched
        return selectChapters(candidates, deduplicateChapters, blockedGroups).also { selected ->
            selected.firstOrNull()?.apply {
                memo = buildJsonObject {
                    memo.forEach { (key, value) -> put(key, value) }
                    put(CHAPTER_LIST_DEDUPLICATED_MEMO, deduplicateChapters)
                    put(CHAPTER_LIST_BLOCKED_GROUPS_MEMO, blockedGroupsSignature)
                    put(CHAPTER_DATA_VERSION_MEMO, CHAPTER_DATA_VERSION)
                }
            }
        }
    }

    private suspend fun getMangaDetail(manga: SManga): Manga = readApi<ApiResponse<Manga>>(mangaApi(manga).build(), getMangaUrl(manga)).result

    private fun parseMangaDetails(detail: Manga): SManga = detail.toSManga(baseUrl.toHttpUrl())

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/title${manga.url}"

    override val supportsRelatedMangas = true

    override suspend fun fetchRelatedMangaList(manga: SManga): List<SManga> {
        val url = mangaApi(manga).addPathSegment("recommended").build()
        return readApi<ApiResponse<MangaItems>>(url, getMangaUrl(manga)).result.items.map {
            it.toBasicSManga(baseUrl.toHttpUrl())
        }
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/${chapter.url}"

    private fun SChapter.chapterId(): Int? = memo[CHAPTER_ID_MEMO]?.int
        ?: getChapterUrl(this).toHttpUrlOrNull()
            ?.pathSegments
            ?.lastOrNull()
            ?.substringBefore("-chapter-")
            ?.toIntOrNull()

    private suspend fun getChapterList(manga: SManga, knownIds: Set<Int>, refreshing: Boolean): List<Chapter> {
        val first = getChapterPage(manga, 1, refreshing)
        val lastPage = first.meta.lastPage
        if (first.items.any { it.id in knownIds } || lastPage <= 1) return first.items
        if (!refreshing || hasSitePass()) {
            val rest = coroutineScope {
                (2..lastPage).map { page -> async { getChapterPage(manga, page, refreshing = false).items } }.awaitAll()
            }
            return first.items + rest.flatten()
        }
        val chapters = first.items.toMutableList()
        for (page in 2..lastPage) {
            val items = getChapterPage(manga, page, refreshing = true).items
            chapters += items
            if (items.any { it.id in knownIds }) break
        }
        return chapters
    }

    private suspend fun getChapterPage(manga: SManga, page: Int, refreshing: Boolean): ChapterItems {
        if (refreshing && !hasSitePass()) chapterListPacer.waitForSlot()
        val url = mangaApi(manga)
            .addPathSegment("chapters")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", CHAPTER_PAGE_LIMIT.toString())
            .addQueryParameter("order[number]", "desc")
            .addQueryParameter("v", "0")
            .addQueryParameter("w", "0")
            .build()
        return readApi<ApiResponse<ChapterItems>>(url, getMangaUrl(manga)).result
    }

    private fun selectChapters(
        allChapters: List<SChapter>,
        shouldDeduplicate: Boolean,
        blockedGroups: Set<String>,
    ): List<SChapter> {
        val uniqueChapters = allChapters.distinctBy(SChapter::url)
        val filteredChapters = if (blockedGroups.isEmpty()) {
            uniqueChapters
        } else {
            uniqueChapters.filter { chapter ->
                chapter.scanlator.orEmpty().trim().lowercase() !in blockedGroups &&
                    chapter.groupId()?.toString() !in blockedGroups
            }
        }

        val finalChapters = if (shouldDeduplicate) {
            val chapterMap = LinkedHashMap<Float, SChapter>()
            deduplicateChapters(chapterMap, filteredChapters)
            chapterMap.values.toList()
        } else {
            filteredChapters
        }

        return finalChapters.sortedByDescending(SChapter::chapter_number)
    }

    private fun deduplicateChapters(
        chapterMap: LinkedHashMap<Float, SChapter>,
        items: List<SChapter>,
    ) {
        for (ch in items) {
            val key = ch.chapter_number
            val current = chapterMap[key]
            if (current == null) {
                chapterMap[key] = ch
            } else {
                val newIsOfficial = ch.isOfficial()
                val currentIsOfficial = current.isOfficial()
                val newIsOfficialGroup = ch.groupId() == OFFICIAL_GROUP_ID
                val currentIsOfficialGroup = current.groupId() == OFFICIAL_GROUP_ID

                val better = when {
                    newIsOfficial && !currentIsOfficial -> true
                    !newIsOfficial && currentIsOfficial -> false
                    newIsOfficialGroup && !currentIsOfficialGroup -> true
                    !newIsOfficialGroup && currentIsOfficialGroup -> false
                    else -> when {
                        ch.votes() > current.votes() -> true
                        ch.votes() < current.votes() -> false
                        else -> (ch.chapterId() ?: 0) > (current.chapterId() ?: 0)
                    }
                }
                if (better) chapterMap[key] = ch
            }
        }
    }

    private fun SChapter.votes(): Int = memo[CHAPTER_VOTES_MEMO]?.int ?: 0

    private fun SChapter.isOfficial(): Boolean = memo[CHAPTER_OFFICIAL_MEMO]?.booleanOrNull == true

    private fun SChapter.groupId(): Int? = memo[CHAPTER_GROUP_ID_MEMO]?.int

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterId = chapter.chapterId() ?: throw Exception("Could not find the chapter id")
        val url = apiUrl.newBuilder()
            .addPathSegment("chapters")
            .addPathSegment(chapterId.toString())
            .addQueryParameter("v", "0")
            .addQueryParameter("w", "0")
            .build()
        val pages = readApi<ApiResponse<ChapterPagesResult>>(url, getChapterUrl(chapter)).result.pages
        return pages.items.mapIndexed { index, image ->
            val imageUrl = image.url.toHttpUrl()
            val altHosts = pages.altHosts(imageUrl.host, index)
            val pageUrl = imageUrl.newBuilder().apply {
                if (altHosts.isNotEmpty()) fragment(ALT_HOSTS_FRAGMENT + altHosts.joinToString(","))
            }.build()
            Page(index, imageUrl = pageUrl.toString())
        }
    }

    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder().removeHeader("Referer").build()

    override fun getFilterList(data: JsonElement?) = sourceFilters().getFilterList()

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = PREF_CONTENT_RATING
            title = "Content rating"
            summary = "Maximum content rating shown in popular, latest, and search " +
                "results. The Content rating filter in search overrides this. " +
                "Current: %s."
            entries = arrayOf("Show all", "Safe only", "Up to Suggestive", "Up to Erotica", "Up to Pornographic")
            entryValues = arrayOf("", "safe", "suggestive", "erotica", "pornographic")
            setDefaultValue(DEFAULT_CONTENT_RATING)
        }.let(screen::addPreference)

        MultiSelectListPreference(screen.context).apply {
            key = PREF_BLOCKED_GENRES
            title = "Blocked genres"
            summary = "Genres always excluded from results. The search filter " +
                "can still include a blocked genre as a one-off override."
            entries = Filters.getGenres().map { it.first }.toTypedArray()
            entryValues = Filters.getGenres().map { it.second }.toTypedArray()
            setDefaultValue(emptySet<String>())
        }.let(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = DEDUPLICATE_CHAPTERS
            title = "Deduplicate Chapters"
            summary = "Remove duplicate chapters from the chapter list.\n" +
                "Official chapters (Comix-marked) are preferred, followed by the highest-voted or most recent."
            setDefaultValue(false)
        }.let(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_BLOCKED_GROUPS
            title = "Blocked groups"
            summary = "Hide chapters from these groups. Comma-separated group names or group IDs (e.g., 'Violet Scans, 307')."
            dialogTitle = "Blocked groups"
            setDefaultValue("")
        }.let(screen::addPreference)
    }

    private fun SharedPreferences.deduplicateChapters() = getBoolean(DEDUPLICATE_CHAPTERS, false)

    private fun SharedPreferences.blockedGroups(): Set<String> = getString(PREF_BLOCKED_GROUPS, "")
        ?.split(",")
        ?.map { it.trim().lowercase() }
        ?.filter { it.isNotEmpty() }
        ?.toSet() ?: emptySet()

    private fun SharedPreferences.blockedGenres(): Set<String> = getStringSet(PREF_BLOCKED_GENRES, emptySet()) ?: emptySet()

    private fun SharedPreferences.contentRating(): String {
        if (contains(PREF_CONTENT_RATING)) {
            return getString(PREF_CONTENT_RATING, DEFAULT_CONTENT_RATING) ?: DEFAULT_CONTENT_RATING
        }
        if (contains(LEGACY_HIDE_NSFW_PREF) && !getBoolean(LEGACY_HIDE_NSFW_PREF, true)) {
            return ""
        }
        return DEFAULT_CONTENT_RATING
    }

    companion object {
        private const val PREF_CONTENT_RATING = "pref_content_rating"
        private const val PREF_BLOCKED_GENRES = "pref_blocked_genres"
        private const val LEGACY_HIDE_NSFW_PREF = "nsfw_pref"
        private const val DEDUPLICATE_CHAPTERS = "pref_deduplicate_chapters"
        private const val PREF_BLOCKED_GROUPS = "pref_scanlator_blacklist"
        private val REMOVED_PREFS = listOf(
            "pref_solve_captcha",
            "pref_poster_quality",
            "pref_default_types",
            "pref_default_demographics",
            "pref_fetch_chapters_until_known",
            "pref_alt_names_in_description",
            "pref_show_extra_info",
            "pref_show_tags_in_genres",
            "pref_score_position",
        )

        private const val DEFAULT_CONTENT_RATING = "suggestive"
        private val chapterListPacer = RequestPacer(minGapMs = 2500, maxGapMs = 5000)
        private const val CHAPTER_PAGE_LIMIT = 100
        private const val BROWSE_PAGE_LIMIT = 28
        private const val BAD_GATEWAY_RETRY_MS = 5000L
        private const val ALT_HOSTS_FRAGMENT = "alt="
        private val STATIC_PATHS = setOf("images", "assets")

        private const val ENCRYPTED_BODY_VERSION = "2"

        private val SITE_HOSTS = setOf("comix.to", "comix.ws")
        private const val CAPTCHA_REQUIRED = "captcha_required"
        private val KEY_REFUSALS = setOf("key_retired", "invalid_token")

        private const val WAF_CHALLENGE_PATH = "/@waf/challenge"
        private const val WAF_VERIFY_PATH = "/@waf/verify"
        private const val WAF_PASS_COOKIE = "waf_pass"
        private val TURNSTILE_SITE_KEY = Regex("""sitekey:\s*["']([^"']+)["']""")
        private const val TURNSTILE_BRIDGE = "turnstileBridge"
        private const val SITE_CHECK_ERROR = "Open in WebView to pass the site's check"

        // Inside the app's two-minute call timeout
        private val CHECK_TIMEOUT = 100.seconds
        private val CHECK_COOLDOWN = 1.minutes
        private val CROP_AFTER = 4.seconds

        private const val OFFICIAL_GROUP_ID = 10702
        private const val CHAPTER_DATA_VERSION = 2
        private const val TAG_ID_CACHE_SIZE = 50
    }
}
