package eu.kanade.tachiyomi.extension.all.mangafire

import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferences
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class MangaFire :
    KeiSource(),
    ConfigurableSource {
    private val langCode: String
        get() = when (lang) {
            "es-419" -> "es-la"
            "pt-BR" -> "pt-br"
            else -> lang
        }

    private val baseUrlHost get() = baseUrl.toHttpUrl().host

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(2) { it.host == baseUrlHost }
        addInterceptor(ChallengeSolverInterceptor({ client.cookieJar }, { solveCaptcha }))
    }

    private val api by lazy { WebApi(baseUrl, client) { headers } }

    private val preferences = getPreferences()

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchMangaList(
        apiPath("/titles") {
            addQueryParameter("order[views_30d]", "desc")
            addQueryParameter("languages[]", langCode)
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "50")
            ContentRatingFilter(contentRating).addToUri(this)
        },
    )

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchMangaList(
        apiPath("/titles") {
            addQueryParameter("order[chapter_updated_at]", "desc")
            addQueryParameter("languages[]", langCode)
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "50")
            ContentRatingFilter(contentRating).addToUri(this)
        },
    )

    private suspend fun fetchMangaList(path: String): MangasPage {
        val data = api.get(path).parseAs<ListResponse<MangaDto>>()
        return MangasPage(data.data.map { it.toSManga() }, data.meta?.hasMore ?: false)
    }

    // Author/artist name to the "authors[]" or "artists[]" parameter and the tag id
    private val authorTagCache = object : LinkedHashMap<String, Pair<String, String>?>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, String>?>?) = size > 20
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val authorQuery = filters.firstInstanceOrNull<AuthorFilter>()?.state.orEmpty().trim()
        var authorTag: Pair<String, String>? = null

        if (authorQuery.isNotBlank()) {
            authorTag = authorTagCache.getOrPut(authorQuery) {
                val path = apiPath("/tags") { addQueryParameter("keyword", authorQuery) }
                api.get(path).parseAs<ListResponse<TagDto>>().data
                    .firstOrNull { it.type == "author" || it.type == "artist" }
                    ?.let { "${it.type}s[]" to it.id.toString() }
            }

            if (authorTag == null) {
                return MangasPage(emptyList(), false)
            }
        }

        val path = apiPath("/titles") {
            if (query.isNotBlank()) {
                addQueryParameter("keyword", query.trim())
            }
            addQueryParameter("languages[]", langCode)
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "50")

            authorTag?.let { (param, id) -> addQueryParameter(param, id) }

            filters
                .filterIsInstance<UriFilter>()
                .forEach { it.addToUri(this) }
        }

        return fetchMangaList(path)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrlHost || url.pathSegments.size < 2) return null
        return fetchMangaDetails(getHid(url.pathSegments[1])).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) withCurrentHid(manga.url, manga.title) { fetchMangaDetails(it) } else manga
        },
        chapters = {
            if (fetchChapters) {
                keepLegacyUrls(withCurrentHid(manga.url, manga.title) { fetchChapters(it, manga.url) }, chapters)
            } else {
                chapters
            }
        },
    )

    // Some titles got a new id with the site's API v2: the old one is a 404 and its page doesn't redirect
    private val movedHids = object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 100
    }

    private suspend fun <T> withCurrentHid(mangaUrl: String, title: String?, block: suspend (hid: String) -> T): T {
        val hid = getHid(mangaUrl)
        movedHids[hid]?.let { return block(it) }
        return try {
            block(hid)
        } catch (e: HttpException) {
            if (e.code != 404) throw e
            val newHid = findMovedHid(mangaUrl, title)?.takeIf { it != hid } ?: throw e
            movedHids[hid] = newHid
            block(newHid)
        }
    }

    private suspend fun findMovedHid(mangaUrl: String, title: String?): String? {
        val lastPart = mangaUrl.removeSuffix("/").substringAfterLast("/")
        val slug = when {
            lastPart.contains(".") -> lastPart.substringBeforeLast(".")
            lastPart.contains("-") -> lastPart.substringAfter("-")
            else -> null
        }
        val keyword = title ?: slug?.replace('-', ' ') ?: return null
        val path = apiPath("/titles") {
            addQueryParameter("keyword", keyword)
            addQueryParameter("limit", "20")
        }
        val results = api.get(path).parseAs<ListResponse<MangaDto>>().data
        return (results.firstOrNull { slug != null && it.slug == slug } ?: results.firstOrNull { it.title.equals(title, ignoreCase = true) })?.id
    }

    private suspend fun fetchMangaDetails(hid: String): SManga = api.get(apiPath("/titles/$hid")).parseAs<DataResponse<MangaDetailsDto>>().data.toSManga()

    private suspend fun fetchChapters(hid: String, mangaUrl: String): List<SChapter> {
        if (showAsVolumes) {
            val volumes = fetchAllPages<VolumeDto>("/titles/$hid/volumes")
                .filter { it.language == langCode }
            if (volumes.isNotEmpty()) return volumes.map { it.toSChapter(mangaUrl) }
        }

        val chapters = fetchAllPages<ChapterDto>("/titles/$hid/chapters").map { it.toSChapter(mangaUrl, langCode) }

        if (!mergeChapters) return chapters

        return chapters
            .sortedBy { chapter ->
                val isOfficial = "official" in chapter.scanlators
                if (preferOfficial) !isOfficial else isOfficial
            }
            .distinctBy { it.chapterNumber }
            .sortedByDescending { it.chapterNumber }
    }

    // Chapters stored before the site's API v2 have numeric ids in their urls. A changed url makes the app delete the
    // chapter and its reading history, so a fetched chapter keeps the url of the stored one with its number.
    private fun keepLegacyUrls(fetched: List<SChapter>, stored: List<SChapter>): List<SChapter> {
        val legacy = stored
            .filter { it.url.substringAfterLast("/").substringBefore("-").all(Char::isDigit) }
            .groupByTo(mutableMapOf()) { it.chapterNumber }
        return fetched.onEach { chapter ->
            val candidates = legacy[chapter.chapterNumber] ?: return@onEach
            val match = candidates.firstOrNull { it.scanlators == chapter.scanlators } ?: candidates.first()
            candidates.remove(match)
            if (candidates.isEmpty()) legacy.remove(chapter.chapterNumber)
            chapter.url = match.url
        }
    }

    private suspend inline fun <reified T> fetchAllPages(path: String): List<T> {
        val pagePath = { page: Int ->
            apiPath(path) {
                addQueryParameter("language", langCode)
                addQueryParameter("order", "desc")
                addQueryParameter("page", page.toString())
                addQueryParameter("limit", "200")
                addQueryParameter("with_total", "1")
            }
        }

        val first = api.get(pagePath(1)).parseAs<ListResponse<T>>()
        val lastPage = first.meta?.lastPage ?: 1
        if (lastPage < 2) return first.data
        val rest = api.getAll((2..lastPage).map(pagePath)).flatMap { it.parseAs<ListResponse<T>>().data }
        return first.data + rest
    }

    override val supportRelatedMangasBySearch = true

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val segments = getChapterUrl(chapter).toHttpUrl().pathSegments
        val last = segments.last()

        val path = if (segments.contains("volume")) {
            "/volumes/$last"
        } else {
            var chapterId = last.substringBefore("-")
            // Chapter ids became alphanumeric with the site's API v2; find a stored numeric one again by its number
            if (chapterId.all(Char::isDigit)) {
                val number = last.substringAfter("-chapter-").substringBefore("-").toFloatOrNull()
                val sameNumber = withCurrentHid(chapter.url.substringBeforeLast("/"), null) { hid ->
                    fetchAllPages<ChapterDto>("/titles/$hid/chapters")
                }.filter { it.number == number }
                val match = sameNumber.firstOrNull { listOfNotNull(it.type) == chapter.scanlators } ?: sameNumber.firstOrNull()
                chapterId = match?.id ?: error("Chapter not found, refresh the chapter list")
            }
            "/chapters/$chapterId"
        }

        val data = api.get(apiPath(path)).parseAs<DataResponse<ChapterPagesDto>>()
        return data.data.pages.items.mapIndexed { index, page ->
            Page(index, imageUrl = page.url)
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        ContentRatingFilter(contentRating),
        Filter.Separator(),
        TypeFilter(),
        Filter.Separator(),
        GenreModeFilter(),
        GenreFilter(),
        Filter.Separator(),
        DemographicFilter(),
        Filter.Separator(),
        ThemeFilter(),
        Filter.Separator(),
        StatusFilter(),
        Filter.Separator(),
        AuthorFilter(),
        YearFromFilter(),
        YearToFilter(),
        MinChapterFilter(),
        Filter.Separator(),
        SortFilter(),
    )

    // A path for WebApi, which sends it to "/api/v2" + path
    private fun apiPath(path: String, query: HttpUrl.Builder.() -> Unit = {}): String {
        val url = "$baseUrl/api/v2$path".toHttpUrl().newBuilder().apply(query).build()
        return url.encodedPath.removePrefix("/api/v2") + url.encodedQuery?.let { "?$it" }.orEmpty()
    }

    private fun getHid(url: String): String {
        val lastPart = url.removeSuffix("/").substringAfterLast("/")
        return when {
            lastPart.contains(".") -> lastPart.substringAfterLast(".")
            lastPart.contains("-") -> lastPart.substringBefore("-")
            else -> lastPart
        }
    }

    private val contentRating: Set<String>
        get() = preferences.getStringSet(CONTENT_RATING_PREF, emptySet()) ?: emptySet()

    private val showAsVolumes: Boolean
        get() = preferences.getBoolean(PREF_SHOW_AS_VOLUMES, false)

    private val mergeChapters: Boolean
        get() = preferences.getBoolean(PREF_MERGE_CHAPTERS, false)

    private val preferOfficial: Boolean
        get() = preferences.getBoolean(PREF_PREFER_OFFICIAL, true)

    private val solveCaptcha: Boolean
        get() = preferences.getBoolean(PREF_SOLVE_CAPTCHA, false)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        MultiSelectListPreference(screen.context).apply {
            key = CONTENT_RATING_PREF
            title = "Content Rating (All by default)"
            entries = CONTENT_RATINGS.map { it.replaceFirstChar { c -> c.uppercase() } }.toTypedArray()
            entryValues = CONTENT_RATINGS.toTypedArray()
            summary = contentRating.joinToString { it.replaceFirstChar { c -> c.uppercase() } }
            setDefaultValue(emptySet<String>())
            setOnPreferenceChangeListener { _, values ->
                @Suppress("UNCHECKED_CAST")
                val selected = values as Set<String>
                this.summary = selected.joinToString { it.replaceFirstChar { c -> c.uppercase() } }
                true
            }
        }.let(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_AS_VOLUMES
            title = "Prefer Volume Release"
            summary = "Lists only the chapters collected in volumes. $SUMMARY_MSG"
            setDefaultValue(false)
        }.also(screen::addPreference)

        val mergeChaptersPref = SwitchPreferenceCompat(screen.context).apply {
            key = PREF_MERGE_CHAPTERS
            title = "Merge duplicate chapters"
            summary = SUMMARY_MSG
            setDefaultValue(false)
        }.also(screen::addPreference)

        val preferOfficialPref = SwitchPreferenceCompat(screen.context).apply {
            key = PREF_PREFER_OFFICIAL
            title = "Prefer official chapters"
            setDefaultValue(true)
            setEnabled(mergeChapters)
        }.also(screen::addPreference)

        mergeChaptersPref.setOnPreferenceChangeListener { _, newValue ->
            preferOfficialPref.setEnabled(newValue as Boolean)
            true
        }

        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SOLVE_CAPTCHA
            title = "Automatically solve shape-selecting captcha"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val CONTENT_RATING_PREF = "pref_content_rating"
        private const val PREF_SHOW_AS_VOLUMES = "show_as_volumes"
        private const val PREF_MERGE_CHAPTERS = "merge_chapters"
        private const val PREF_PREFER_OFFICIAL = "prefer_official"
        private const val PREF_SOLVE_CAPTCHA = "solve_captcha"
        private const val SUMMARY_MSG = "Requires Chapter List Refresh to Apply"
    }
}
