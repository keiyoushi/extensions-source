package eu.kanade.tachiyomi.extension.all.comicklive

import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceScreen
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferences
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.Jsoup
import java.lang.Thread.sleep
import kotlin.time.Instant

@Source
abstract class Comick :
    KeiSource(),
    ConfigurableSource {

    private val preferences = getPreferences()

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor { chain ->
            val request = chain.request()

            var response = chain.proceed(request)
            var retries = 0

            while (response.code == 429 && retries++ < 10) {
                response.close()
                sleep(500)

                response = chain.proceed(
                    request.newBuilder()
                        .url(request.url.newBuilder().fragment("retry").build())
                        .build(),
                )
            }
            response
        }
        rateLimit(2) {
            it.fragment != "retry" && "covers" !in it.pathSegments
        }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$baseUrl/api/comics/top".toHttpUrl().newBuilder().apply {
            val days = when (page) {
                1, 4 -> 7
                2, 5 -> 30
                3, 6 -> 90
                else -> throw UnsupportedOperationException()
            }
            val type = when (page) {
                1, 2, 3 -> "follow"
                4, 5, 6 -> "most_follow_new"
                else -> throw UnsupportedOperationException()
            }
            addQueryParameter("day", days.toString())
            addQueryParameter("type", type)
        }.build()

        val data = client.get(url, Fetch.XHR).parseAs<Data<List<BrowseComic>>>()

        return MangasPage(
            mangas = data.data.map(BrowseComic::toSManga),
            hasNextPage = page < 6,
        )
    }

    private var latestNextCursor: String? = null
    private var searchNextCursor: String? = null

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        if (page == 1) {
            latestNextCursor = null
        } else {
            checkNotNull(latestNextCursor) { "Can't load page $page before page 1" }
        }

        val url = "$baseUrl/api/chapters/latest".toHttpUrl().newBuilder().apply {
            addQueryParameter("order", "new")
            addQueryParameter("page", page.toString())
            if (page > 1) addQueryParameter("cursor", latestNextCursor)
        }.build()

        val data = client.get(url, Fetch.XHR).parseAs<SearchResponse>()

        latestNextCursor = data.cursor

        return MangasPage(
            mangas = data.data.map(BrowseComic::toSManga),
            hasNextPage = data.cursor != null,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl) = parseDetails(client.get(url, Fetch.DOCUMENT))

    private val spaceSlashRegex = Regex("[ /]")
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (page == 1) {
            searchNextCursor = null
        } else {
            checkNotNull(searchNextCursor) { "Can't load page $page before page 1" }
        }

        val url = "$baseUrl/api/search".toHttpUrl().newBuilder().apply {
            filters.firstInstance<SortFilter>().let {
                addQueryParameter("order_by", it.selected)
                addQueryParameter("order_direction", if (it.state!!.ascending) "asc" else "desc")
            }
            filters.firstInstanceOrNull<GenreFilter>()?.let { genre ->
                genre.included.forEach {
                    addQueryParameter("genres", it)
                }
                genre.excluded.forEach {
                    addQueryParameter("excludes", it)
                }
            }
            filters.firstInstanceOrNull<TagFilterText>()?.let { text ->
                text.state.split(",").filter(String::isNotBlank).forEach {
                    val value = it.trim().lowercase().replace(spaceSlashRegex, "-")
                    addQueryParameter(
                        if (value.startsWith("-")) "excluded_tags" else "tags",
                        value.replaceFirst("-", ""),
                    )
                }
            }
            filters.firstInstanceOrNull<TagFilters>()?.let { tags ->
                tags.state.forEach { letter ->
                    letter.included.forEach {
                        addQueryParameter("tags", it)
                    }
                    letter.excluded.forEach {
                        addQueryParameter("excluded_tags", it)
                    }
                }
            }
            filters.firstInstance<DemographicFilter>().checked.forEach {
                addQueryParameter("demographic", it)
            }
            filters.firstInstance<CreatedAtFilter>().selected?.let {
                addQueryParameter("time", it)
            }
            filters.firstInstance<TypeFilter>().checked.forEach {
                addQueryParameter("country", it)
            }
            filters.firstInstance<MinimumChaptersFilter>().state.let {
                if (it.isNotBlank()) {
                    if (it.toIntOrNull() == null) {
                        throw Exception("Invalid minimum chapters value: $it")
                    }
                    addQueryParameter("minimum", it)
                }
            }
            filters.firstInstance<StatusFilter>().selected?.let {
                addQueryParameter("status", it)
            }
            filters.firstInstance<ReleaseFrom>().selected?.let {
                addQueryParameter("from", it)
            }
            filters.firstInstance<ReleaseTo>().selected?.let {
                addQueryParameter("to", it)
            }
            filters.firstInstance<ContentRatingFilter>().selected?.let {
                addQueryParameter("content_rating", it)
            }
            addQueryParameter("showAll", "false")
            addQueryParameter("exclude_mylist", "false")
            if (query.isNotBlank()) {
                if (query.trim().length < 3) {
                    throw Exception("Query must be at least 3 characters")
                }
                addQueryParameter("q", query.trim())
            }
            addQueryParameter("type", "comic")
            if (page > 1) {
                addQueryParameter("cursor", searchNextCursor)
            }
        }.build()

        val data = client.get(url, Fetch.XHR).parseAs<SearchResponse>()

        searchNextCursor = data.cursor

        return MangasPage(
            mangas = data.data.map(BrowseComic::toSManga),
            hasNextPage = data.cursor != null,
        )
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/comic/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) parseDetails(client.get(getMangaUrl(manga), Fetch.DOCUMENT)) else manga },
        chapters = { if (fetchChapters) getChapterList(manga) else chapters },
    )

    private fun parseDetails(response: Response): SManga {
        val data = response.asJsoup()
            .selectFirst("#comic-data")!!.data()
            .parseAs<ComicData>()

        return SManga.create().apply {
            title = data.title
            url = data.slug
            thumbnailUrl = data.thumbnail
            status = when (data.status) {
                1 -> SManga.Status.ONGOING
                2 -> if (data.translationCompleted) SManga.Status.COMPLETED else SManga.Status.PUBLISHING_FINISHED
                3 -> SManga.Status.CANCELLED
                4 -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            }
            author = data.authors.joinToString { it.name }
            artist = data.artists.joinToString { it.name }
            description = buildString {
                val des = Jsoup.parseBodyFragment(data.desc).wholeText()
                    .replace(Regex("\\s+"), " ") // collapse multiple whitespaces into a single space
                    .replace(Regex("(?<=[^.]{12})(?<!\\bMr|\\bMs|\\bMrs|\\bDr|\\bProf|\\bSr|\\bJr|\\bVol|\\bCh)\\.\\s+"), ".\n\n") // insert line breaks after periods
                    .replace(Regex("(?<=[^:]{12})(?<!\\b[a-zA-Z]{1,10}):\\s+"), ":\n\n") // insert line breaks after colons
                    .trim()
                append(des)

                if (data.titles.isNotEmpty()) {
                    append("\n\n Alternative Titles: \n")
                    data.titles.forEach {
                        append("- ", it.title.trim(), "\n")
                    }
                }
            }.trim()
            genres = buildList {
                when (data.country) {
                    "jp" -> add("Manga")
                    "cn" -> add("Manhua")
                    "ko" -> add("Manhwa")
                }
                when (data.contentRating) {
                    "suggestive" -> add("Content Rating: Suggestive")
                    "erotica" -> add("Content Rating: Erotica")
                }
                addAll(data.genres.map { it.genres.name })
            }
        }
    }

    private suspend fun getChapterList(manga: SManga): List<SChapter> {
        val languages = languageWhitelist
        val url = "$baseUrl/api/comics/${manga.url}/chapter-list".toHttpUrl().newBuilder().apply {
            if (languages.size == 1) {
                addQueryParameter("lang", languages.first())
            } else if (languages.size > 1) {
                addQueryParameter("lang", "settings")
                languages.forEach { addQueryParameter("langSettings[]", it) }
            }
        }.build()

        val data = client.get(url, Fetch.XHR).parseAs<ChapterList>()
        val chapters = data.data.toMutableList()

        coroutineScope {
            (2..data.pagination.lastPage).map {
                async {
                    val pageUrl = url.newBuilder()
                        .addQueryParameter("page", it.toString())
                        .build()

                    client.get(pageUrl, Fetch.XHR).parseAs<ChapterList>().data
                }
            }.awaitAll().forEach(chapters::addAll)
        }

        return chapters.map {
            SChapter.create().apply {
                this.url = "/comic/${manga.url}/${it.hid}-chapter-${it.chap}-${it.lang}"
                name = buildString {
                    if (!it.vol.isNullOrBlank()) {
                        append("Vol. ", it.vol, " ")
                    }
                    append("Ch. ", it.chap)
                    if (!it.title.isNullOrBlank()) {
                        append(": ", it.title)
                    }
                }
                dateUpload = Instant.tryParse(it.createdAt)
                scanlators = it.groups
                language = it.lang
            }
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val data = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
            .selectFirst("#sv-data")!!.data()
            .parseAs<PageListData>()

        return data.chapter.images.mapIndexed { index, image ->
            Page(index, imageUrl = image.url)
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get("$baseUrl/api/metadata", Fetch.XHR).parseAs<Metadata>().toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf(
            SortFilter(),
            DemographicFilter(),
            TypeFilter(),
        )

        val metadata = data?.parseAs<Metadata>()
        metadata?.genres?.takeIf { it.isNotEmpty() }?.let { filters.add(GenreFilter(it)) }
        metadata?.tags?.takeIf { it.isNotEmpty() }?.let { filters.add(TagFilters(it)) }

        filters.addAll(
            listOf(
                Filter.Separator(),
                Filter.Header("Separate tags with commas (,)"),
                Filter.Header("Prepend with dash (-) to exclude"),
                TagFilterText(),
                Filter.Separator(),
                CreatedAtFilter(),
                MinimumChaptersFilter(),
                StatusFilter(),
                ContentRatingFilter(),
                ReleaseFrom(),
                ReleaseTo(),
            ),
        )

        return FilterList(filters)
    }

    private val languageWhitelist: Set<String>
        get() = preferences.getStringSet(LANGUAGE_WHITELIST, setOf("en")).orEmpty()

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        MultiSelectListPreference(screen.context).apply {
            key = LANGUAGE_WHITELIST
            title = "Chapter Languages"
            summary = "Leave empty for All"
            entries = LANGUAGES.map { it.first }.toTypedArray()
            entryValues = LANGUAGES.map { it.second }.toTypedArray()
            setDefaultValue(setOf("en"))
        }.also(screen::addPreference)
    }

    private companion object {
        private const val LANGUAGE_WHITELIST = "language_whitelist"

        // All of /api/languages, even at comic_count 0: that counter misses most translated chapters
        private val LANGUAGES = arrayOf(
            "English" to "en",
            "Portuguese (Brazil)" to "pt-br",
            "Spanish (Latin America)" to "es-419",
            "Russian" to "ru",
            "Vietnamese" to "vi",
            "French" to "fr",
            "Polish" to "pl",
            "Indonesian" to "id",
            "Turkish" to "tr",
            "Italian" to "it",
            "Spanish" to "es",
            "Ukrainian" to "uk",
            "Arabic" to "ar",
            "Chinese (Traditional)" to "zh-hk",
            "Hungarian" to "hu",
            "Chinese" to "zh",
            "German" to "de",
            "Korean" to "ko",
            "Thai" to "th",
            "Catalan" to "ca",
            "Bulgarian" to "bg",
            "Persian" to "fa",
            "Romanian" to "ro",
            "Czech" to "cs",
            "Mongolian" to "mn",
            "Portuguese" to "pt",
            "Hebrew" to "he",
            "Hindi" to "hi",
            "Filipino" to "tl",
            "Malay" to "ms",
            "Finnish" to "fi",
            "Basque" to "eu",
            "Kazakh" to "kk",
            "Serbian" to "sr",
            "Burmese" to "my",
            "Japanese" to "ja",
            "Greek" to "el",
            "Dutch" to "nl",
            "Bengali" to "bn",
            "Uzbek" to "uz",
            "Esperanto" to "eo",
            "Georgian" to "ka",
            "Lithuanian" to "lt",
            "Danish" to "da",
            "Tamil" to "ta",
            "Swedish" to "sv",
            "Belarusian" to "be",
            "Galician" to "gl",
            "Chuvash" to "cv",
            "Croatian" to "hr",
            "Latin" to "la",
            "Urdu" to "ur",
            "Nepali" to "ne",
            "Norwegian" to "no",
            "Albanian" to "sq",
            "Irish" to "ga",
            "Javanese" to "jv",
            "Telugu" to "te",
            "Slovenian" to "sl",
            "Estonian" to "et",
            "Azerbaijani" to "az",
            "Slovak" to "sk",
            "Afrikaans" to "af",
            "Latvian" to "lv",
        )
    }
}
