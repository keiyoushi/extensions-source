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
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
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
        addInterceptor(VrfSigner().interceptor())
        addInterceptor(ChallengeSolverInterceptor({ client.cookieJar }, { solveCaptcha }))
    }

    override fun Headers.Builder.configureHeaders() = apply {
        set("Accept", "application/json")
    }

    private val preferences = getPreferences()

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$baseUrl/api/titles".toHttpUrl().newBuilder().apply {
            addQueryParameter("order[views_30d]", "desc")
            addQueryParameter("languages[]", langCode)
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "50")
            ContentRatingFilter(contentRating).addToUri(this)
        }.build()
        return parseMangaList(client.get(url, Fetch.XHR))
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$baseUrl/api/titles".toHttpUrl().newBuilder().apply {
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
        val mangas = data.items.map { it.toSManga() }
        return MangasPage(mangas, data.meta?.hasNext ?: false)
    }

    private val authorIdCache = object : LinkedHashMap<String, String?>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String?>?) = size > 20
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val authorQuery = filters.firstInstanceOrNull<AuthorFilter>()?.state.orEmpty().trim()
        var authorId: String? = null

        if (authorQuery.isNotBlank()) {
            authorId = authorIdCache.getOrPut(authorQuery) {
                val tagUrl = "$baseUrl/api/tags".toHttpUrl().newBuilder().apply {
                    addQueryParameter("keyword", authorQuery)
                }.build()
                val tags = client.get(tagUrl, Fetch.XHR).parseAs<TagResponse>()
                tags.data.firstOrNull { it.type == "author" || it.type == "artist" }?.id?.toString()
            }

            if (authorId == null) {
                return MangasPage(emptyList(), false)
            }
        }

        val url = "$baseUrl/api/titles".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addQueryParameter("keyword", query.trim())
            }
            addQueryParameter("languages[]", langCode)
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "50")

            if (authorId != null) {
                addQueryParameter("authors[]", authorId)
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

    private suspend fun fetchMangaDetails(hid: String): SManga = client.get("$baseUrl/api/titles/$hid", Fetch.XHR).parseAs<MangaDetailsResponse>().data.toSManga()

    private suspend fun fetchChapters(hid: String, mangaUrl: String): List<SChapter> {
        if (showAsVolumes) {
            val volumes = client.get("$baseUrl/api/titles/$hid/volumes", Fetch.XHR).parseAs<ApiResponse<VolumeDto>>().items
                .filter { it.language == langCode }
            if (volumes.isNotEmpty()) return volumes.map { it.toSChapter(mangaUrl) }
        }

        val chapters = fetchAllChapters(hid).map { it.toSChapter(mangaUrl, langCode) }

        if (!mergeChapters) return chapters

        return chapters
            .sortedBy { chapter ->
                val isOfficial = "official" in chapter.scanlators
                if (preferOfficial) !isOfficial else isOfficial
            }
            .distinctBy { it.chapterNumber }
            .sortedByDescending { it.chapterNumber }
    }

    private suspend fun fetchAllChapters(hid: String): List<ChapterDto> = coroutineScope {
        fun url(page: Int) = "$baseUrl/api/titles/$hid/chapters".toHttpUrl().newBuilder()
            .addQueryParameter("language", langCode)
            .addQueryParameter("sort", "number")
            .addQueryParameter("order", "desc")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", "200")
            .build()

        val first = client.get(url(1), Fetch.XHR).parseAs<ApiResponse<ChapterDto>>()
        val rest = (2..(first.meta?.lastPage ?: 1)).map { page ->
            async { client.get(url(page), Fetch.XHR).parseAs<ApiResponse<ChapterDto>>().items }
        }
        first.items + rest.awaitAll().flatten()
    }

    override val supportRelatedMangasBySearch = true

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val segments = getChapterUrl(chapter).toHttpUrl().pathSegments
        val last = segments.last()

        val url = if (segments.contains("volume")) {
            "$baseUrl/api/volumes/$last"
        } else {
            val chapterId = last.substringBefore("-").toLongOrNull() ?: error("Refresh manga")
            "$baseUrl/api/chapters/$chapterId"
        }

        val data = client.get(url, Fetch.XHR).parseAs<PagesResponse>()
        return data.data.pages.mapIndexed { index, page ->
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
