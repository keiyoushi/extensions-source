package eu.kanade.tachiyomi.extension.all.mangafire

import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferences
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response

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
        addInterceptor(VrfSigner { client }.interceptor())
        addInterceptor(ChallengeSolverInterceptor({ client.cookieJar }, { solveCaptcha }))
    }

    override fun Headers.Builder.configureHeaders() = apply {
        set("Accept", "application/json")
    }

    private val preferences = getPreferences()

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$baseUrl/api/v2/titles".toHttpUrl().newBuilder().apply {
            addQueryParameter("order[views_30d]", "desc")
            addQueryParameter("languages[]", langCode)
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "50")
            ContentRatingFilter(contentRating).addToUri(this)
        }.build()
        return parseMangaList(client.get(url, Fetch.XHR))
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$baseUrl/api/v2/titles".toHttpUrl().newBuilder().apply {
            addQueryParameter("order[chapter_updated_at]", "desc")
            addQueryParameter("languages[]", langCode)
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "50")
            ContentRatingFilter(contentRating).addToUri(this)
        }.build()
        return parseMangaList(client.get(url, Fetch.XHR))
    }

    private fun parseMangaList(response: Response): MangasPage {
        val data = response.parseAs<ApiResponse<MangaDto>>()
        val mangas = data.data.map { it.toSManga() }
        return MangasPage(mangas, data.meta?.hasMore ?: false)
    }

    private val authorTagCache = object : LinkedHashMap<String, TagDto?>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TagDto?>?) = size > 20
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val authorQuery = filters.firstInstanceOrNull<AuthorFilter>()?.state.orEmpty().trim()

        val authorTag = authorQuery.takeIf { it.isNotBlank() }?.let { keyword ->
            authorTagCache.getOrPut(keyword) {
                val tagUrl = "$baseUrl/api/v2/tags".toHttpUrl().newBuilder().apply {
                    addQueryParameter("keyword", keyword)
                }.build()
                val tags = client.get(tagUrl, Fetch.XHR).parseAs<TagResponse>()
                tags.data.firstOrNull { it.type == "author" || it.type == "artist" }
            } ?: return MangasPage(emptyList(), false)
        }

        val url = "$baseUrl/api/v2/titles".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addQueryParameter("keyword", query.trim())
            }
            addQueryParameter("languages[]", langCode)
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "50")

            if (authorTag != null) {
                addQueryParameter(if (authorTag.type == "artist") "artists[]" else "authors[]", authorTag.id.toString())
            }

            filters
                .filterIsInstance<UriFilter>()
                .forEach { it.addToUri(this) }
        }.build()

        return parseMangaList(client.get(url, Fetch.XHR))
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
    ): SMangaUpdate {
        val hid = getHid(manga.url)

        return SMangaUpdate(
            manga = { if (fetchDetails) fetchMangaDetails(hid) else manga },
            chapters = { if (fetchChapters) fetchChapters(hid, manga.url) else chapters },
        )
    }

    private suspend fun fetchMangaDetails(hid: String): SManga = client.get("$baseUrl/api/v2/titles/$hid", Fetch.XHR).parseAs<MangaDetailsResponse>().data.toSManga()

    private suspend fun fetchChapters(hid: String, mangaUrl: String): List<SChapter> {
        val memo = buildJsonObject { put(MEMO_MANGA_URL, mangaUrl) }

        if (showAsVolumes) {
            val volumes = fetchAllPages("$baseUrl/api/v2/titles/$hid/volumes") { it.parseAs<ApiResponse<VolumeDto>>() }
            if (volumes.isNotEmpty()) return volumes.map { it.toSChapter(memo) }
        }

        val chapters = fetchAllPages("$baseUrl/api/v2/titles/$hid/chapters") { it.parseAs<ApiResponse<ChapterDto>>() }
            .map { it.toSChapter(memo) }

        if (!mergeChapters) return chapters

        return chapters
            .sortedBy { chapter ->
                val isOfficial = "official" in chapter.scanlators
                if (preferOfficial) !isOfficial else isOfficial
            }
            .distinctBy { it.chapterNumber }
            .sortedByDescending { it.chapterNumber }
    }

    private suspend fun <T> fetchAllPages(endpoint: String, parse: (Response) -> ApiResponse<T>): List<T> = coroutineScope {
        fun url(page: Int) = endpoint.toHttpUrl().newBuilder()
            .addQueryParameter("language", langCode)
            .addQueryParameter("order", "desc")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", "200")
            .addQueryParameter("with_total", "1")
            .build()

        val first = parse(client.get(url(1), Fetch.XHR))
        val rest = (2..(first.meta?.lastPage ?: 1)).map { page ->
            async { parse(client.get(url(page), Fetch.XHR)).data }
        }
        first.data + rest.awaitAll().flatten()
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val mangaUrl = chapter.memo.getStringOrNull(MEMO_MANGA_URL) ?: error("Refresh manga")
        val path = if (chapter.url.startsWith(VOLUME_PREFIX)) chapter.url else "chapter/${chapter.url}"
        return "$baseUrl$mangaUrl/$path"
    }

    override val supportsRelatedMangas = true

    override val supportRelatedMangasBySearch = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val url = "$baseUrl/api/v2/titles/${getHid(manga.url)}/recommendations".toHttpUrl().newBuilder().apply {
            addQueryParameter("languages[]", langCode)
            addQueryParameter("page", "1")
            addQueryParameter("limit", "30")
            ContentRatingFilter(contentRating).addToUri(this)
        }.build()
        return client.get(url, Fetch.XHR).parseAs<ApiResponse<MangaDto>>().data.map { it.toSManga() }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // Older versions saved the chapter's web path
        if (chapter.url.startsWith("/")) error("Refresh manga")

        val endpoint = if (chapter.url.startsWith(VOLUME_PREFIX)) {
            "volumes/${chapter.url.removePrefix(VOLUME_PREFIX)}"
        } else {
            "chapters/${chapter.url}"
        }

        val data = client.get("$baseUrl/api/v2/$endpoint", Fetch.XHR).parseAs<PagesResponse>()
        return data.data.pages.items.mapIndexed { index, page ->
            Page(index, imageUrl = page.url)
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/api/v2/filter-options", Fetch.XHR)
        .parseAs<FilterOptionsResponse>().data.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val options = data?.parseAs<FilterOptionsDto>()
        return FilterList(
            buildList<Filter<*>> {
                add(ContentRatingFilter(contentRating))
                add(Filter.Separator())
                add(TypeFilter())
                add(Filter.Separator())
                if (options != null) {
                    add(GenreModeFilter())
                    add(GenreFilter(options.genres))
                    add(Filter.Separator())
                    add(ThemeFilter(options.themes))
                    add(Filter.Separator())
                    add(DemographicFilter(options.demographics))
                    add(Filter.Separator())
                }
                add(StatusFilter())
                add(Filter.Separator())
                add(AuthorFilter())
                add(YearFromFilter())
                add(YearToFilter())
                add(MinChapterFilter())
                add(Filter.Separator())
                add(SortFilter())
            },
        )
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
        // Volume ids have the same form as chapter ids, so the prefix keeps the two apart
        const val VOLUME_PREFIX = "volume/"
        private const val MEMO_MANGA_URL = "manga_url"

        private const val CONTENT_RATING_PREF = "pref_content_rating"
        private const val PREF_SHOW_AS_VOLUMES = "show_as_volumes"
        private const val PREF_MERGE_CHAPTERS = "merge_chapters"
        private const val PREF_PREFER_OFFICIAL = "prefer_official"
        private const val PREF_SOLVE_CAPTCHA = "solve_captcha"
        private const val SUMMARY_MSG = "Requires Chapter List Refresh to Apply"
    }
}
