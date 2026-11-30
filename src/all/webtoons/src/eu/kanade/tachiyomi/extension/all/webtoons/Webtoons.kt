package eu.kanade.tachiyomi.extension.all.webtoons

import android.util.Base64
import android.util.LruCache
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.lib.textinterceptor.TextInterceptor
import keiyoushi.lib.textinterceptor.TextInterceptorHelper
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.IOException
import java.net.SocketException
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Calendar
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Source
abstract class Webtoons :
    KeiSource(),
    ConfigurableSource {
    // Due to lang code getting more specific for zh-Hant
    private val langCode: String get() = if (lang == "zh-Hant") "zh-hant" else lang
    private val localeForCookie: String get() = if (lang == "zh-Hant") "zh_TW" else lang

    private val mobileUrl get() = "https://m.${baseUrl.toHttpUrl().host.removePrefix("www.")}"

    override val supportRelatedMangasBySearch = true

    override fun OkHttpClient.Builder.configureClient() = apply {
        addCookie(
            domain = { baseUrl.toHttpUrl().host.removePrefix("www.") },
            cookies = {
                listOf(
                    "ageGatePass" to "true",
                    "locale" to localeForCookie,
                    "needGDPR" to "false",
                )
            },
        )
        addInterceptor { chain ->
            // m.webtoons.com throws an SSL error that can be solved by a simple retry
            try {
                chain.proceed(chain.request())
            } catch (e: SocketException) {
                chain.proceed(chain.request())
            }
        }
        addInterceptor(TextInterceptor())
        addInterceptor(::audioIntercept)
        rateLimit(1) { it.host == mobileUrl.toHttpUrl().host }
    }

    private val preferences by getPreferencesLazy()

    override suspend fun getPopularManga(page: Int): MangasPage {
        val ranking = when (page) {
            1 -> "trending"
            2 -> "popular"
            3 -> "originals"
            4 -> "canvas"
            else -> throw Exception("page > 4 not available")
        }

        val document = client.get("$baseUrl/$langCode/ranking/$ranking", Fetch.DOCUMENT).asJsoup()
        val entries = document.select(".webtoon_list li a")
            .map(::mangaFromElement)

        return MangasPage(entries, hasNextPage = ranking != "canvas")
    }

    private fun mangaFromElement(element: Element): SManga = SManga.create().apply {
        setUrlWithoutDomain(element.absUrl("href"))
        title = element.selectFirst(".title, .subj")!!.text()
        thumbnail_url = element.selectFirst("img")?.absUrl("src")
    }

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        val day = when (Calendar.getInstance().get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "monday"
            Calendar.TUESDAY -> "tuesday"
            Calendar.WEDNESDAY -> "wednesday"
            Calendar.THURSDAY -> "thursday"
            Calendar.FRIDAY -> "friday"
            Calendar.SATURDAY -> "saturday"
            Calendar.SUNDAY -> "sunday"
            else -> throw Exception("Unknown day of week")
        }

        val document = client.get("$baseUrl/$langCode/originals/$day?sortOrder=UPDATE", Fetch.DOCUMENT).asJsoup()
        val entries = document.select(".webtoon_list li a")
            .map(::mangaFromElement)

        return MangasPage(entries, hasNextPage = false)
    }

    override val supportsFilterFetching: Boolean get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val originals = client.get("$baseUrl/$langCode/genres", Fetch.DOCUMENT).asJsoup()
            .select("a[data-genre][href*=/genres/]")
        val canvas = client.get("$baseUrl/$langCode/canvas/list?genreTab=ALL", Fetch.DOCUMENT).asJsoup()
            .select("a[href*=genreTab]:not(.pg_page):not(.pg_next):not(.pg_prev)")

        return buildJsonObject {
            putJsonObject("originals") {
                originals.forEach { put("genres/" + it.absUrl("href").toHttpUrl().pathSegments.last(), it.text()) }
            }
            putJsonObject("canvas") {
                canvas.forEach {
                    val genre = it.absUrl("href").toHttpUrl().queryParameter("genreTab")
                    if (!genre.isNullOrEmpty()) put("canvas/list?genreTab=$genre", it.text())
                }
            }
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        // Originals and Canvas name the same genre "slice_of_life" and "SLICE_OF_LIFE"
        val groups = data?.parseAs<Map<String, Map<String, String>>>().orEmpty()
        fun group(key: String, slug: (String) -> String?) = groups[key].orEmpty()
            .mapNotNull { (path, name) -> slug(path)?.let { it.lowercase() to (path to name) } }
            .toMap()
        val originals = group("originals") { it.removePrefix("genres/") }
        val canvas = group("canvas") { path -> path.substringAfter("genreTab=").takeIf { it != "ALL" } }
        val genres = (originals.keys + canvas.keys).map { slug ->
            Genre(
                name = (originals[slug] ?: canvas[slug])!!.second,
                originals = originals[slug]?.first,
                canvas = canvas[slug]?.first,
            )
        }.sortedBy { it.name }

        return FilterList(
            Filter.Header("Text search uses Type only"),
            SearchType(),
            Filter.Separator(),
            UpdateDayFilter(),
            GenreFilter(genres),
            Filter.Header("Update day is used instead of Genre when both are set"),
            SortFilter(),
        )
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) {
            val type = filters.firstInstanceOrNull<SearchType>()?.selected
            val day = filters.firstInstanceOrNull<UpdateDayFilter>()?.selected
            val genre = filters.firstInstanceOrNull<GenreFilter>()?.selected
            val path = when {
                day != null -> "originals/$day"
                genre != null -> if ((type == "canvas" && genre.canvas != null) || genre.originals == null) genre.canvas else genre.originals
                type == "canvas" -> "canvas/list?genreTab=ALL"
                type == "originals" -> "ranking/originals"
                else -> return getPopularManga(page)
            }!!
            return browseManga(path, filters.firstInstanceOrNull<SortFilter>()?.selected, page)
        }

        val url = baseUrl.toHttpUrl().newBuilder().apply {
            var searchTypeAdded = false
            addPathSegment(langCode)
            addPathSegment("search")
            filters.firstInstanceOrNull<SearchType>()?.selected?.also {
                searchTypeAdded = true
                addPathSegment(it)
            }
            addQueryParameter("keyword", query)
            if (page > 1 && searchTypeAdded) {
                addQueryParameter("page", page.toString())
            }
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val entries = document.select(".webtoon_list li a").map(::mangaFromElement)
        val hasNextPage = document.selectFirst("a.pagination[aria-current=true] + a") != null

        return MangasPage(entries, hasNextPage)
    }

    // Only Canvas lists are paginated; Originals genre and day pages hold every title at once.
    private suspend fun browseManga(path: String, sortOrder: String?, page: Int): MangasPage {
        val url = "$baseUrl/$langCode/$path".toHttpUrl().newBuilder().apply {
            sortOrder?.let { setQueryParameter("sortOrder", it) }
            if (page > 1) setQueryParameter("page", page.toString())
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val entries = document.select(".webtoon_list li a, .challenge_lst li a").map(::mangaFromElement)
        val hasNextPage = document.selectFirst(".paginate a[aria-current=true] + a") != null

        return MangasPage(entries, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val titleNo = url.queryParameter("title_no")?.toIntOrNull() ?: return null
        val path = url.pathSegments
        if (path.size < 3) return null

        // Every language ships as its own source; only the matching one resolves the link.
        if (path[0] != langCode) return null

        val manga = SManga.create().apply {
            setUrlWithoutDomain(
                baseUrl.toHttpUrl().newBuilder()
                    .apply { if (path[1] == "canvas") addPathSegment("challenge") }
                    .addPathSegment("episodeList")
                    .addQueryParameter("titleNo", titleNo.toString())
                    .build()
                    .toString(),
            )
        }

        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = coroutineScope {
        // details and the episode list are on different hosts
        val detailsAsync = async { if (fetchDetails) fetchMangaDetails(manga) else manga }
        val chaptersAsync = async { if (fetchChapters) fetchChapterList(manga) else chapters }

        SMangaUpdate(manga = detailsAsync.await(), chapters = chaptersAsync.await())
    }

    private suspend fun fetchMangaDetails(manga: SManga): SManga {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val detailElement = document.selectFirst(".detail_header .info")
        val infoElement = document.selectFirst("#_asideDetail")

        return SManga.create().apply {
            setUrlWithoutDomain(document.location())
            title = document.selectFirst("h1.subj, h3.subj")!!.text()
            author = detailElement?.selectFirst(".author:nth-of-type(1)")?.ownText()
                ?: detailElement?.selectFirst(".author_area")?.ownText()
            artist = detailElement?.selectFirst(".author:nth-of-type(2)")?.ownText()
                ?: detailElement?.selectFirst(".author_area")?.ownText() ?: author
            genre = detailElement?.select(".genre").orEmpty().joinToString { it.text() }
            description = MarkdownDescription.Builder()
                .description(infoElement?.selectFirst("p.summary"))
                .build()
            status = with(infoElement?.selectFirst("p.day_info")?.text().orEmpty()) {
                when {
                    contains("UP") || contains("EVERY") || contains("NOUVEAU") -> SManga.ONGOING
                    contains("END") || contains("COMPLETED") || contains("TERMINÉ") -> SManga.COMPLETED
                    else -> SManga.UNKNOWN
                }
            }
            thumbnail_url = run {
                val bannerFile = document.selectFirst(".detail_header .thmb img")
                    ?.absUrl("src")
                    ?.toHttpUrl()
                    ?.pathSegments
                    ?.lastOrNull()
                val oldThumbFile = manga.thumbnail_url
                    ?.toHttpUrl()
                    ?.pathSegments
                    ?.lastOrNull()
                val thumbnail = document.selectFirst("head meta[property=\"og:image\"]")
                    ?.absUrl("content")

                // replace banner image for toons in library
                if (oldThumbFile != null && oldThumbFile != bannerFile) {
                    manga.thumbnail_url
                } else {
                    thumbnail
                }
            }
        }
    }

    private suspend fun fetchChapterList(manga: SManga): List<SChapter> {
        val webtoonUrl = getMangaUrl(manga).toHttpUrl()
        val titleId = webtoonUrl.queryParameter("title_no")
            ?: webtoonUrl.queryParameter("titleNo")
            ?: throw Exception("Migrate from $name to $name")

        val type = run {
            val path = webtoonUrl.pathSegments.filter(String::isNotEmpty)

            // older url pattern, people have in their library
            if (webtoonUrl.encodedPath.contains("episodeList")) {
                when (path[0]) {
                    // "/episodeList?titleNo=1049"
                    "episodeList" -> "webtoon"

                    // "/challenge/episodeList?titleNo=304446"
                    "challenge" -> "canvas"

                    else -> throw Exception("Migrate from $name to $name")
                }
            } else {
                // "/en/canvas/meme-girls/list?title_no=304446"
                if (path[1] == "canvas") {
                    "canvas"
                } else {
                    "webtoon"
                }
            }
        }

        val url = mobileUrl.toHttpUrl().newBuilder().apply {
            addPathSegments("api/v1")
            addPathSegment(type)
            addPathSegment(titleId)
            addPathSegment("episodes")
            addQueryParameter("pageSize", "99999")
            if (type == "canvas") {
                addQueryParameter("readingLanguageCode", langCode)
            }
        }.build()

        val result = client.get(url, Fetch.XHR.from("$mobileUrl/")).parseAs<EpisodeListResponse>()

        var recognized = 0
        var unrecognized = 0

        val chapters = result.result.episodeList.onEach { episode ->
            val match = episodeNoRegex
                .find(episode.episodeTitle)
                ?.groupValues
                ?.takeIf { it[6].isEmpty() } // skip mini/bonus episodes

            episode.chapterNumber = match?.get(11)?.toFloat() ?: -1f
            episode.seasonNumber = match?.get(4)?.takeIf(String::isNotBlank)?.toInt() ?: 1

            if (episode.chapterNumber == -1f) {
                unrecognized++
            } else {
                recognized++
            }
        }

        if (useSequentialNumberingPref() || unrecognized > recognized) {
            chapters.onEachIndexed { index, chapter ->
                chapter.chapterNumber = (index + 1).toFloat()
            }
        } else {
            var maxChapterNumber = 0f
            var currentSeason = 1
            var seasonOffset = 0f

            chapters.forEachIndexed { idx, chapter ->
                if (chapter.chapterNumber != -1f) {
                    val originalNumber = chapter.chapterNumber

                    // Check if we've moved to a new season
                    if (chapter.seasonNumber > currentSeason) {
                        currentSeason = chapter.seasonNumber
                        if (originalNumber <= maxChapterNumber) {
                            seasonOffset = maxChapterNumber
                        }
                    }

                    chapter.chapterNumber = seasonOffset + originalNumber
                    maxChapterNumber = maxOf(maxChapterNumber, chapter.chapterNumber)
                } else {
                    val previous = chapters.getOrNull(idx - 1)
                    if (previous == null) {
                        chapter.chapterNumber = 0f
                    } else {
                        chapter.chapterNumber = previous.chapterNumber + 0.01f
                    }
                }
            }
        }

        return chapters.map { episode ->
            SChapter.create().apply {
                this.url = episode.viewerLink
                name = buildString {
                    append(Parser.unescapeEntities(episode.episodeTitle, false))
                    append(" (ch. ", NUMBER_FORMAT.format(episode.chapterNumber), ")")
                    if (episode.hasBgm) {
                        append(" ♫")
                    }
                }
                date_upload = episode.exposureDateMillis
                chapter_number = episode.chapterNumber
            }
        }.asReversed()
    }

    // season number - 4 capture group
    // possible bonus/mini/special episode - 6 capture group
    // episode number - 11 capture group
    private val episodeNoRegex = Regex(
        """(?:(s(eason)?|saison|part|vol(ume)?)\s*\.?\s*(\d+).*?)?(.*?(mini|bonus|special).*?)?(e(p(isode)?)?|ch(apter)?)\s*\.?\s*(\d+(\.\d+)?)""",
        RegexOption.IGNORE_CASE,
    )

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val useMaxQuality = useMaxQualityPref()

        val imageUrls = document.select("div#_imageList > img").map { it.attr("data-url") }
        val pages = imageUrls.mapIndexed { i, url ->
            val imageUrl = url.toHttpUrl()

            if (useMaxQuality && imageUrl.queryParameter("type") == "q90") {
                val newImageUrl = imageUrl.newBuilder().apply {
                    removeAllQueryParameters("type")
                }.build()
                Page(i, imageUrl = newImageUrl.toString())
            } else {
                Page(i, imageUrl = imageUrl.toString())
            }
        }.toMutableList()

        if (pages.isEmpty()) {
            pages.addAll(
                fetchMotionToonPages(document),
            )
        }

        if (showAuthorsNotesPref()) {
            val note = document.select("div.creator_note p.author_text").text()

            if (note.isNotEmpty()) {
                val creator = document.select("div.creator_note .author_name span").text()

                pages += Page(
                    pages.size,
                    imageUrl = TextInterceptorHelper.createUrl("Author's Notes from $creator", note),
                )
            }
        }

        document.selectFirst("script:containsData(__audioProperties__)")?.data()
            ?.let { BGM_LIST_REGEX.find(it)?.groupValues?.get(1) }
            ?.let {
                try {
                    it.parseAs<List<EpisodeBgm>>()
                } catch (_: SerializationException) {
                    null
                }
            }
            ?.trackPerPage(imageUrls, pages.size)
            ?.forEachIndexed { i, audioId ->
                if (audioId != null) pages[i].backgroundMusicUrl = audioTokenUrl(audioId)
            }

        return pages
    }

    private fun audioTokenUrl(audioId: String) = HttpUrl.Builder()
        .scheme("https")
        .host(AUDIO_HOST)
        .addPathSegments(AUDIO_TOKEN_PATH.trim('/'))
        .addPathSegment(audioId)
        .addPathSegments("audio/token")
        .addQueryParameter("quality", "MIDDLE")
        .addQueryParameter("acceptCodecs", "AAC,MP3")
        .build()
        .toString()

    private val audioUrls = LruCache<HttpUrl, AudioInfo>(16)

    private fun audioIntercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (url.host != AUDIO_HOST || !url.encodedPath.startsWith(AUDIO_TOKEN_PATH)) return chain.proceed(request)

        val audio = synchronized(audioUrls) {
            audioUrls[url]?.takeIf { Instant.fromEpochSeconds(it.expireTime) - Clock.System.now() > AUDIO_URL_MARGIN }
                ?: run {
                    val response = chain.proceed(Request.Builder().url(url).headers(headers).fetch(Fetch.XHR).build())
                    if (!response.isSuccessful) return response
                    try {
                        val playToken = response.parseAs<ResultDto<PlayTokenResult>>().result.playToken
                        String(Base64.decode(playToken, Base64.URL_SAFE)).parseAs<PlayTokenPayload>().audioInfo
                    } catch (e: IllegalArgumentException) {
                        throw IOException("Unreadable audio token", e)
                    }.also { audioUrls.put(url, it) }
                }
        }
        return chain.proceed(request.newBuilder().url(audio.url).build())
    }

    private suspend fun fetchMotionToonPages(document: Document): List<Page> {
        val docString = document.toString()

        val docUrl = DOC_URL_REGEX.find(docString)!!.groupValues[1]
        val motionToonPath = MOTION_TOON_PATH_REGEX.find(docString)!!.groupValues[1]
        val motionToonImages = client.get(docUrl, Fetch.XHR).parseAs<MotionToonResponse>().assets.images

        return motionToonImages.entries
            .filter { it.key.contains("layer") }
            .mapIndexed { i, entry ->
                Page(i, imageUrl = motionToonPath + entry.value)
            }
    }

    private fun showAuthorsNotesPref() = preferences.getBoolean(SHOW_AUTHORS_NOTES_KEY, false)
    private fun useMaxQualityPref() = preferences.getBoolean(USE_MAX_QUALITY_KEY, false)
    private fun useSequentialNumberingPref() = preferences.getBoolean(USE_SEQUENTIAL_NUMBERING_KEY, false)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_AUTHORS_NOTES_KEY
            title = "Show author's notes"
            summary = "Enable to see the author's notes at the end of chapters (if they're there)."
            setDefaultValue(false)
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = USE_MAX_QUALITY_KEY
            title = "Use maximum quality images"
            summary = "Enable to load images in maximum quality."
            setDefaultValue(false)
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = USE_SEQUENTIAL_NUMBERING_KEY
            title = "Use sequential chapter numbering"
            summary = "Enable to use sequential numbering instead of official episode numbers."
            setDefaultValue(false)
        }.also(screen::addPreference)
    }
}

private const val AUDIO_HOST = "apis.naver.com"
private const val AUDIO_TOKEN_PATH = "/audiocweb/audiocplayogwweb/play/audio/"
private val AUDIO_URL_MARGIN = 5.minutes
private val BGM_LIST_REGEX = Regex("""episodeBgmList:\s*(\[.*?])\s*[,}]""")
private val NUMBER_FORMAT = DecimalFormat("#.##", DecimalFormatSymbols(Locale.ROOT))
private val DOC_URL_REGEX = Regex("""documentURL:.*?'(.*?)'""")
private val MOTION_TOON_PATH_REGEX = Regex("""jpg:.*?'(.*?)\{""")

private const val SHOW_AUTHORS_NOTES_KEY = "showAuthorsNotes"
private const val USE_MAX_QUALITY_KEY = "useMaxQuality"
private const val USE_SEQUENTIAL_NUMBERING_KEY = "useSequentialNumbering"
