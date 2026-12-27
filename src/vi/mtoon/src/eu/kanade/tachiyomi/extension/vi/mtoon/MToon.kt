package eu.kanade.tachiyomi.extension.vi.mtoon

import android.content.SharedPreferences
import androidx.preference.CheckBoxPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.text.Normalizer
import kotlin.time.Clock
import kotlin.time.Instant

@Source
abstract class MToon :
    KeiSource(),
    ConfigurableSource {

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val adultContent: Boolean get() = preferences.getBoolean(PREF_ADULT, false)

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    private val supabaseHeaders: Headers
        get() = headersBuilder()
            .set("apikey", SUPABASE_KEY)
            .set("Authorization", "Bearer $SUPABASE_KEY")
            .set("accept-profile", "public")
            .build()

    private fun supabase(table: String): HttpUrl = "$SUPABASE_URL/rest/v1/$table".toHttpUrl()

    private val cdnUrl: String get() = "https://cdn.${baseUrl.toHttpUrl().host}"

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchComics().sortedFor("views").toMangaPage()

    private fun List<ComicDto>.toMangaPage(): MangasPage = MangasPage(map { it.toSManga(cdnUrl) }, hasNextPage = false)

    private fun List<ComicDto>.sortedFor(sort: String): List<ComicDto> = when (sort) {
        "created" -> sortedByDescending { Instant.tryParse(it.publishedAt ?: it.createdAt) }
        "views" -> sortedByDescending { it.viewCount ?: 0L }
        "likes" -> sortedByDescending { it.likeCount ?: 0L }
        "rating" -> sortedByDescending { it.ratingAvg ?: 0.0 }
        else -> sortedByDescending { Instant.tryParse(it.lastChapterAt) }
    }

    private suspend fun fetchComics(adult: Boolean = adultContent): List<ComicDto> {
        val url = supabase("comics").newBuilder()
            .addQueryParameter("select", LIST_SELECT)
            .addQueryParameter("is_published", "eq.true")
            .addQueryParameter("chapters.published_at", "not.is.null")
            .addQueryParameter("chapters.published_at", "lte.${Clock.System.now()}")
            .apply {
                if (adult) {
                    addQueryParameter("is_adult", "eq.true")
                } else {
                    addQueryParameter("is_explicit", "eq.false")
                }
            }
            .addQueryParameter("chapters.order", "number.desc")
            .addQueryParameter("chapters.limit", "2")
            .addQueryParameter("order", "view_count.desc")
            .addQueryParameter("limit", "500")
            .build()
        return client.get(url, supabaseHeaders, Fetch.XHR).parseAs<List<ComicDto>>()
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchComics().sortedFor("updated").toMangaPage()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val content = filters.firstInstanceOrNull<ContentFilter>()?.toUriPart() ?: "all"
        val types = filters.selectedValues<TypeFilter>()
        val genres = filters.selectedValues<GenreFilter>().map { it.lowercase() }
        val matchAnyGenre = filters.firstInstanceOrNull<GenreModeFilter>()?.state == true
        val tags = filters.selectedValues<TagFilter>().map { it.lowercase() }
        val statuses = filters.selectedValues<StatusFilter>()
        val teams = filters.selectedValues<TeamFilter>()
        val sort = filters.firstInstanceOrNull<SortFilter>()?.toUriPart() ?: "updated"

        val mangas = fetchComics()
            .search(query)
            .filter { comic ->
                comic.matchesContent(content) &&
                    (types.isEmpty() || comic.types.any { it in types }) &&
                    comic.matchesGenres(genres, matchAnyGenre) &&
                    comic.matchesTags(tags) &&
                    (statuses.isEmpty() || (comic.status ?: "releasing") in statuses) &&
                    (teams.isEmpty() || (comic.team ?: "") in teams)
            }
            .sortedFor(sort)
        return mangas.toMangaPage()
    }

    private fun List<ComicDto>.search(query: String): List<ComicDto> {
        val raw = query.trim().lowercase()
        if (raw.isEmpty()) return this
        val normalized = normalize(raw)
        fun matches(value: String?): Boolean = value != null &&
            (value.lowercase().contains(raw) || normalize(value).contains(normalized))
        return filter { comic ->
            matches(comic.title) || matches(comic.originalTitle) || matches(comic.author) || matches(comic.artist) ||
                comic.genresList.any { matches(it) } || comic.tagsList.any { matches(it) } ||
                comic.hashtags.any { matches(it) } || matches(comic.team)
        }
    }

    private fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(COMBINING_MARKS, "")
        .replace('đ', 'd')
        .replace('Đ', 'd')
        .lowercase()

    private fun ComicDto.matchesContent(content: String): Boolean = when (content) {
        "safe" -> isAdult != true
        "sex" -> isExplicit
        "adult" -> if (adultContent) !isExplicit else isAdult == true
        else -> true
    }

    private fun ComicDto.matchesGenres(selected: List<String>, matchAny: Boolean): Boolean {
        if (selected.isEmpty()) return true
        val comicGenres = genresList.map { it.lowercase() }
        return if (matchAny) selected.any { it in comicGenres } else comicGenres.containsAll(selected)
    }

    private fun ComicDto.matchesTags(selected: List<String>): Boolean = selected.isEmpty() || tagsList.map { it.lowercase() }.containsAll(selected)

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        val genres = async { fetchGenres() }
        val normal = async { fetchComics(adult = false) }
        val adult = async { fetchComics(adult = true) }
        val normalComics = normal.await()
        val adultComics = adult.await()
        FilterData(
            genres = genres.await(),
            tags = normalComics.rankedTags(),
            teams = normalComics.rankedTeams(),
            adultTags = adultComics.rankedTags(),
            adultTeams = adultComics.rankedTeams(),
        ).toJsonElement()
    }

    private suspend fun fetchGenres(): List<String> {
        val url = supabase("genres").newBuilder()
            .addQueryParameter("select", "name")
            .addQueryParameter("order", "name.asc")
            .build()
        return client.get(url, supabaseHeaders, Fetch.XHR).parseAs<List<NameDto>>().map { it.name }
    }

    private fun List<ComicDto>.rankedTags(): List<String> {
        val counts = linkedMapOf<String, Pair<String, Int>>()
        forEach { comic ->
            comic.tagsList.forEach { tag ->
                val (label, count) = counts[tag.lowercase()] ?: (tag to 0)
                counts[tag.lowercase()] = label to (count + 1)
            }
        }
        return counts.values.sortedByDescending { it.second }.map { it.first }
    }

    private fun List<ComicDto>.rankedTeams(): List<String> = mapNotNull { it.team }
        .groupingBy { it }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .map { it.key }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterData = data?.parseAs<FilterData>()
        val tags = (if (adultContent) filterData?.adultTags else filterData?.tags).orEmpty()
        val teams = (if (adultContent) filterData?.adultTeams else filterData?.teams).orEmpty()
        return FilterList(
            buildList {
                add(SortFilter())
                add(ContentFilter(adultContent))
                add(TypeFilter())
                filterData?.genres?.takeIf { it.isNotEmpty() }?.let {
                    add(GenreFilter(it))
                    add(GenreModeFilter())
                }
                if (tags.isNotEmpty()) add(TagFilter(tags))
                add(StatusFilter())
                if (teams.isNotEmpty()) add(TeamFilter(teams))
            },
        )
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchComic(manga.url).toSManga(cdnUrl) else manga },
        chapters = {
            if (fetchChapters) {
                val team = teamFromExtra(manga) ?: fetchComicOrNull(manga.url)?.team
                val scanlators = listOfNotNull(team)
                fetchChapterList(manga, scanlators)
            } else {
                chapters
            }
        },
    )

    private fun teamFromExtra(manga: SManga): String? = manga.extraInfo
        .firstOrNull { it.label == "Nhóm dịch" }
        ?.value
        ?.split(",")
        ?.firstOrNull()
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    private suspend fun fetchComic(slug: String): ComicDto = fetchComicOrNull(slug) ?: error("Comic not found: $slug")

    private suspend fun fetchComicOrNull(slug: String): ComicDto? {
        val url = supabase("comics").newBuilder()
            .addQueryParameter("select", COMIC_FIELDS)
            .addQueryParameter("slug", "eq.$slug")
            .addQueryParameter("is_published", "eq.true")
            .addQueryParameter("limit", "1")
            .build()
        return client.get(url, supabaseHeaders, Fetch.XHR).parseAs<List<ComicDto>>().firstOrNull()
    }

    private suspend fun fetchChapterList(manga: SManga, scanlators: List<String> = emptyList()): List<SChapter> {
        val comicId = manga.memo["comic_id"]?.stringOrNull ?: fetchComicId(manga.url)
        val url = supabase("chapters").newBuilder()
            .addQueryParameter("select", CHAPTER_FIELDS)
            .addQueryParameter("comic_id", "eq.$comicId")
            .addQueryParameter("published_at", "not.is.null")
            .addQueryParameter("published_at", "lte.${Clock.System.now()}")
            .addQueryParameter("order", "number.desc")
            .addQueryParameter("limit", "2000")
            .build()
        return client.get(url, supabaseHeaders, Fetch.XHR).parseAs<List<ChapterDto>>().map { it.toSChapter(manga.url, scanlators) }
    }

    private suspend fun fetchComicId(slug: String): String {
        val url = supabase("comics").newBuilder()
            .addQueryParameter("select", "id")
            .addQueryParameter("slug", "eq.$slug")
            .addQueryParameter("is_published", "eq.true")
            .addQueryParameter("limit", "1")
            .build()
        return client.get(url, supabaseHeaders, Fetch.XHR).parseAs<List<IdDto>>().first().id
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        return fetchComicOrNull(slug)?.toSManga(cdnUrl)?.apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/truyen/${manga.url}"

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = fetchComics(adult = false)
        .filter { it.slug != manga.url }
        .sortedFor("updated")
        .take(RELATED_LIMIT)
        .map { it.toSManga(cdnUrl) }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterId = chapter.memo["chapter_id"]?.stringOrNull ?: resolveChapterId(chapter)
        val response = client.get(
            "$baseUrl/api/chapters/$chapterId/pages",
            Fetch.XHR.from(getChapterUrl(chapter)),
            ensureSuccess = false,
        )
        if (response.code == 403) {
            response.close()
            return emptyList()
        }
        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            throw HttpException(code)
        }
        return response.parseAs<PagesResponse>().pages.mapIndexed { index, page -> Page(index, imageUrl = page.url) }
    }

    private suspend fun resolveChapterId(chapter: SChapter): String {
        val segments = getChapterUrl(chapter).toHttpUrl().pathSegments
        val comicId = fetchComicId(segments[1])
        val number = segments[2].removePrefix("chuong-")
        val url = supabase("chapters").newBuilder()
            .addQueryParameter("select", "id")
            .addQueryParameter("comic_id", "eq.$comicId")
            .addQueryParameter("number", "eq.$number")
            .addQueryParameter("limit", "1")
            .build()
        return client.get(url, supabaseHeaders, Fetch.XHR).parseAs<List<IdDto>>().first().id
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        CheckBoxPreference(screen.context).apply {
            key = PREF_ADULT
            title = "Bật nội dung 18+"
            summary = "Hiện thị nội dung người lớn"
            setDefaultValue(false)
        }.let(screen::addPreference)
    }

    companion object {
        private const val SUPABASE_URL = "https://yonwfcwtboqjvfbybysh.supabase.co"
        private const val SUPABASE_KEY = "sb_publishable_w7u2Egd-7GkIJanKAzos0A_QEtL81yu"
        private const val PREF_ADULT = "pref_adult"
        private const val RELATED_LIMIT = 4
        private val COMBINING_MARKS = Regex("[\u0300-\u036f]")

        private const val CHAPTER_FIELDS = "id,number,title,label,published_at,view_count"

        private const val COMIC_FIELDS = "id,slug,title,original_title,author,artist,synopsis,cover_key,cover_url," +
            "banner_key,banner_url,status,rating_avg,rating_count,like_count,follow_count,view_count,release_year," +
            "is_adult,is_explicit,published_at,created_at,last_chapter_at,groups(name)," +
            "comic_genres(genres(name)),comic_tags(tags(name))"

        private const val LIST_SELECT = "$COMIC_FIELDS,chapters(number,label,published_at)"
    }
}
