package eu.kanade.tachiyomi.extension.all.webtoons

import android.util.LruCache
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.textinterceptor.TextInterceptor
import keiyoushi.lib.textinterceptor.TextInterceptorHelper
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.net.SocketException
import java.time.LocalDate
import java.util.Locale
import kotlin.io.encoding.Base64
import kotlin.math.round
import kotlin.math.roundToLong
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

    override val supportsRelatedMangas = true
    override val supportRelatedMangasBySearch = true

    // Image CDN hotlink-blocks requests without a webtoons.com Referer (403)
    override fun Headers.Builder.configureHeaders() = apply {
        set("Referer", "https://www.webtoons.com/")
    }

    override fun OkHttpClient.Builder.configureClient() = apply {
        addCookie(
            domain = { "webtoons.com" },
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
        rateLimit(1) { it.host == mobileUrl.toHttpUrl().host }
    }

    private val preferences by getPreferencesLazy()

    // Signed media urls per audio id
    private val audioUrls = LruCache<String, AudioInfo>(10)

    override suspend fun getPopularMangaList(page: Int): MangasPage {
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

    private fun mangaFromElement(element: Element) = SManga(
        url = getUrlWithoutDomain(element.absUrl("href")),
        title = element.selectFirst(".title, .subj")!!.text(),
        thumbnailUrl = element.selectFirst("img")?.absUrl("src")?.toSWebtoonHost(),
    )

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val day = LocalDate.now().dayOfWeek.name.lowercase()

        val url = "$baseUrl/$langCode/originals".toHttpUrl().newBuilder()
            .addPathSegment(day)
            .addQueryParameter("sortOrder", "UPDATE")
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val entries = document.select(".webtoon_list li a")
            .map(::mangaFromElement)

        return MangasPage(entries, hasNextPage = false)
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val originals = client.get("$baseUrl/$langCode/genres", Fetch.DOCUMENT).asJsoup()
            .select("a[data-genre][href*=/genres/]")
        val canvasUrl = "$baseUrl/$langCode/canvas/list".toHttpUrl().newBuilder().addQueryParameter("genreTab", "ALL").build()
        val canvas = client.get(canvasUrl, Fetch.DOCUMENT).asJsoup()
            .select("a[href*=genreTab]:not(.pg_page):not(.pg_next):not(.pg_prev)")

        return GenrePaths(
            originals = originals.associate { "genres/" + it.absUrl("href").toHttpUrl().pathSegments.last() to it.text() },
            canvas = canvas.mapNotNull { element ->
                element.absUrl("href").toHttpUrl().queryParameter("genreTab")
                    ?.takeIf(String::isNotEmpty)
                    ?.let { "canvas/list?genreTab=$it" to element.text() }
            }.toMap(),
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        // Originals and Canvas name the same genre "slice_of_life" and "SLICE_OF_LIFE"
        val paths = data?.parseAs<GenrePaths>()
        fun group(names: Map<String, String>?, slug: (String) -> String?) = names.orEmpty()
            .mapNotNull { (path, name) -> slug(path)?.let { it.lowercase() to (path to name) } }
            .toMap()
        val originals = group(paths?.originals) { it.removePrefix("genres/") }
        val canvas = group(paths?.canvas) { path -> path.substringAfter("genreTab=").takeIf { it != "ALL" } }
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
        val type = filters.firstInstanceOrNull<SearchType>()?.selected
        if (query.isBlank()) {
            val day = filters.firstInstanceOrNull<UpdateDayFilter>()?.selected
            val genre = filters.firstInstanceOrNull<GenreFilter>()?.selected
            val path = when {
                day != null -> "originals/$day"
                genre != null -> genre.canvas.takeIf { type == "canvas" } ?: genre.originals ?: genre.canvas
                type == "canvas" -> "canvas/list?genreTab=ALL"
                type == "originals" -> "ranking/originals"
                else -> return getPopularMangaList(page)
            }!!
            return browseManga(path, filters.firstInstanceOrNull<SortFilter>()?.selected, page)
        }

        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment(langCode)
            addPathSegment("search")
            type?.let(::addPathSegment)
            addQueryParameter("keyword", query)
            if (page > 1 && type != null) addQueryParameter("page", page.toString())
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

        val listPath = if (path[1] == "canvas") "/challenge/episodeList" else "/episodeList"

        val listUrl = "$baseUrl$listPath".toHttpUrl().newBuilder().addQueryParameter("titleNo", titleNo.toString()).build()
        return fetchMangaDetails(listUrl.toString(), thumbnailUrl = null).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        // details and the episode list are on different hosts
        manga = { if (fetchDetails) fetchMangaDetails(getMangaUrl(manga), manga.thumbnailUrl) else manga },
        chapters = { if (fetchChapters) fetchChapterList(manga) else chapters },
    )

    // [thumbnailUrl]: the stored cover, kept over the page's og:image unless it is the details banner
    private suspend fun fetchMangaDetails(url: String, thumbnailUrl: String?): SManga {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val detailElement = document.selectFirst(".detail_header .info")
        val infoElement = document.selectFirst("#_asideDetail")
        // Originals name every creator below a role, "Art by"; Canvas pages only have the header's names
        val creators = document.select(".ly_creator_in > p.by").mapNotNull { role -> role.nextElementSibling()?.let { role.text() to it.text() } }
            .ifEmpty { detailElement?.select(".author_area .author").orEmpty().map { null to it.text() } }
        val (artists, authors) = creators.partition { (role) -> role in ART_ROLES }
        val bannerFile = document.selectFirst(".detail_header .thmb img")?.absUrl("src")?.toHttpUrl()?.pathSegments?.last()
        val state = document.selectFirst("script:containsData(episodeListParam)")?.data().orEmpty()
        val regionalRatings = REGIONAL_RATINGS_REGEX.find(state)?.groupValues?.get(1)?.parseAs<Map<String, String>>().orEmpty().values

        return SManga(
            url = getUrlWithoutDomain(document.location().toHttpUrl().newBuilder().removeAllQueryParameters("readingLanguageCode").build().toString()),
            title = document.selectFirst("h1.subj, h3.subj")!!.text(),
            thumbnailUrl = (
                thumbnailUrl?.takeIf { it.toHttpUrl().pathSegments.last() != bannerFile }
                    ?: document.selectFirst("head meta[property=\"og:image\"]")?.attr("content")
                )?.toSWebtoonHost(),
            banner = document.selectFirst(".detail_bg")?.attr("style")?.substringAfter("url('", "")?.substringBefore("')")?.ifEmpty { null }?.toSWebtoonHost(),
            author = authors.ifEmpty { artists }.names(),
            artist = artists.ifEmpty { authors }.names(),
            genres = detailElement?.select(".genre").orEmpty().map { it.text() },
            description = MarkdownDescription.Builder()
                .description(infoElement?.selectFirst("p.summary"))
                .build(),
            status = when {
                infoElement?.selectFirst(".txt_ico_up") != null -> SManga.Status.ONGOING
                infoElement?.selectFirst(".txt_ico_completed") != null -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            // Only Canvas pages have it
            originalLanguage = SOURCE_LANGUAGE_REGEX.find(state)?.groupValues?.get(1)?.let { Locale.forLanguageTag(it).toLanguageTag() },
            // The site shows the rating of the reader's region, this is the strictest one
            contentRating = when {
                "isMatureTitle: true" in state || "MATURE" in regionalRatings -> SManga.ContentRating.Mature
                "YOUNG_ADULT" in regionalRatings || "TEEN" in regionalRatings -> SManga.ContentRating.Teen
                "ALL_AGES" in regionalRatings -> SManga.ContentRating.Everyone
                else -> null
            },
            stats = SManga.Stats(
                views = infoElement?.selectFirst(".ico_view + .cnt")?.text()?.parseSiteCount(),
                followers = infoElement?.selectFirst(".ico_subscribe + .cnt")?.text()?.parseSiteCount(),
            ),
        )
    }

    private fun List<Pair<String?, String>>.names() = map { it.second }.distinct().joinToString().ifEmpty { null }

    // "1.3B", "154 960" (French), "31JT" and "1,2M" (Indonesian million and billion), "3,279.1萬" and "1.5億" (Chinese)
    private fun String.parseSiteCount(): Long? {
        val multiplier = when (last()) {
            '萬' -> 10_000
            '億' -> 100_000_000
            else -> {
                val count = if (lang == "id") replace("M", "B").replace("JT", "M") else this
                return count.replace(" ", "").parseCount()
            }
        }
        return (dropLast(1).replace(",", "").toDouble() * multiplier).roundToLong()
    }

    // "You may also like", which Canvas pages don't have
    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        if ("/canvas/" in manga.url) return emptyList()
        return client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
            .select(".detail_other a")
            .map { element -> mangaFromElement(element).apply { thumbnailUrl = thumbnailUrl?.replace("?type=a92", "?type=q90") } }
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

            episode.chapterNumber = match?.get(11)?.toDouble() ?: -1.0
            episode.seasonNumber = match?.get(4)?.takeIf(String::isNotBlank)?.toInt() ?: 1

            if (episode.chapterNumber == -1.0) {
                unrecognized++
            } else {
                recognized++
            }
        }

        if (useSequentialNumberingPref() || unrecognized > recognized) {
            chapters.forEachIndexed { index, chapter ->
                chapter.chapterNumber = (index + 1).toDouble()
            }
        } else {
            var maxChapterNumber = 0.0
            var currentSeason = 1
            var seasonOffset = 0.0

            chapters.forEachIndexed { idx, chapter ->
                if (chapter.chapterNumber != -1.0) {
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
                    // rounded because 0.01 steps drift as a Double (3.0299999999999994)
                    chapter.chapterNumber = chapters.getOrNull(idx - 1)?.let { round((it.chapterNumber + 0.01) * 100) / 100 } ?: 0.0
                }
            }
        }

        return chapters.map { episode ->
            // Adding a season's offset can drift as a Double (3.3000000000000003)
            val number = (round(episode.chapterNumber * 100) / 100).toString().removeSuffix(".0")
            SChapter(
                url = episode.viewerLink,
                name = "${Parser.unescapeEntities(episode.episodeTitle, false)} (ch. $number)",
                number = episode.chapterNumber,
                dateUpload = episode.exposureDateMillis,
                thumbnail = episode.thumbnail?.let { SChapter.Thumbnail("$THUMBNAIL_HOST$it?type=f160_151", 160.0 / 151) },
                hasMusic = episode.hasBgm,
            )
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

        val imageUrls = document.select("div#_imageList > img")
            .map { it.attr("data-url").ifEmpty { it.absUrl("src") } }
            .filter { it.isNotEmpty() }
        val pages = imageUrls.mapIndexed { i, url ->
            val imageUrl = url.toHttpUrl()
            val pageUrl = if (useMaxQuality && imageUrl.queryParameter("type") == "q90") {
                imageUrl.newBuilder().removeAllQueryParameters("type").build()
            } else {
                imageUrl
            }
            Page(i, imageUrl = pageUrl.toString().toSWebtoonHost())
        }.ifEmpty { fetchMotionToonPages(document) }.toMutableList()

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

        // After the author's notes, so the last track covers them too
        document.selectFirst("script:containsData(__audioProperties__)")?.data()
            ?.let { BGM_LIST_REGEX.find(it)?.groupValues?.get(1)?.parseAs<List<EpisodeBgm>>() }
            ?.trackPerPage(imageUrls, pages.size)
            ?.forEachIndexed { i, audioId -> pages[i].musicKey = audioId }

        return pages
    }

    override suspend fun getMusicRequest(page: Page): Request {
        val audioId = page.musicKey!!
        // Refetched before it expires mid-track
        val audio = audioUrls[audioId]?.takeIf { Instant.fromEpochSeconds(it.expireTime) - Clock.System.now() > 5.minutes }
            ?: run {
                val tokenUrl = "https://apis.naver.com/audiocweb/audiocplayogwweb/play/audio".toHttpUrl().newBuilder()
                    .addPathSegment(audioId)
                    .addPathSegments("audio/token")
                    .addQueryParameter("quality", "MIDDLE")
                    .addQueryParameter("acceptCodecs", "AAC,MP3")
                    .build()
                val playToken = client.get(tokenUrl, Fetch.XHR.from("$mobileUrl/")).parseAs<ResultDto<AudioToken>>().result.playToken
                Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(playToken).decodeToString().parseAs<PlayToken>().audioInfo
                    .also { audioUrls.put(audioId, it) }
            }
        return Request.Builder().url(audio.url).headers(headers).fetch(Fetch.MEDIA.from("$mobileUrl/")).build()
    }

    private suspend fun fetchMotionToonPages(document: Document): List<Page> {
        val html = document.toString()
        val docUrl = DOCUMENT_URL_REGEX.find(html)!!.groupValues[1]
        val motionToonPath = MOTION_TOON_PATH_REGEX.find(html)!!.groupValues[1]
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

private const val SHOW_AUTHORS_NOTES_KEY = "showAuthorsNotes"
private const val USE_MAX_QUALITY_KEY = "useMaxQuality"
private const val USE_SEQUENTIAL_NUMBERING_KEY = "useSequentialNumbering"

// Episode thumbnails as the site's own episode list loads them: 160x151, cropped to fill
private const val THUMBNAIL_HOST = "https://swebtoon-phinf.pstatic.net"

// The author info roles that mean drawing, in the site's languages
private val ART_ROLES = setOf("Art by", "Zeichnungen von", "Dessin par", "Digambar oleh", "Arte por", "ภาพโดย", "繪圖")

private val REGIONAL_RATINGS_REGEX = Regex("""regionalContentRatingMap:\s*(\{.*?\})""")
private val SOURCE_LANGUAGE_REGEX = Regex("""sourceLanguageCode:\s*"([^"]+)"""")

private val BGM_LIST_REGEX = Regex("""episodeBgmList:\s*(\[(?:\{.*?\})?\])""")

private val DOCUMENT_URL_REGEX = Regex("""documentURL:.*?'(.*?)'""")
private val MOTION_TOON_PATH_REGEX = Regex("""jpg:.*?'(.*?)\{""")

// webtoon-phinf.pstatic.net hotlink-blocks (403) requests without a
// webtoons.com Referer, which breaks downloads/covers in clients that
// fetch image URLs without source headers. The same files on
// swebtoon-phinf.pstatic.net serve 200 with identical bytes.
private fun String.toSWebtoonHost() = replace("://webtoon-phinf.pstatic.net", "://swebtoon-phinf.pstatic.net")
