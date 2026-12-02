package eu.kanade.tachiyomi.extension.pt.taiyo

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class Taiyo : KeiSource() {
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(permits = 3, period = 1.seconds)

    // ============================== Popular ===============================

    override suspend fun getPopularManga(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(0)))

    // =============================== Latest ===============================

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        val allowedRatings = DEFAULT_CONTENT_RATINGS.joinToString(",")
        val url = "$API_URL/chapters/latest".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("perPage", "100")
            .addQueryParameter("contentRating", allowedRatings)
            .addQueryParameter("language", "pt_br")
            .build()

        val result = client.get(url, Fetch.XHR)
            .parseAs<ApiResponseDto<List<LatestChapterDto>>>()

        val mangas = result.data
            .filter { it.language.equals("pt_br", ignoreCase = true) }
            .distinctBy { it.mediaId }
            .map { item ->
                SManga.create().apply {
                    this.url = "/media/${item.mediaId}"
                    title = item.mediaTitle
                    thumbnail_url = item.mediaCoverUrl
                }
            }

        val hasNextPage = result.meta?.hasNextPage ?: false
        return MangasPage(mangas, hasNextPage)
    }

    // =============================== Search ===============================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) {
            return null
        }
        val id = url.pathSegments.getOrNull(1) ?: return null
        return fetchMangaDetails(id)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val selectedRatings = mutableListOf<String>()
        val selectedTypes = mutableListOf<String>()
        val selectedStatuses = mutableListOf<String>()
        val selectedDemographies = mutableListOf<String>()
        var sortOption: List<SortOptionDto>? = null

        filters.forEach { filter ->
            when (filter) {
                is ContentRatingFilter -> {
                    filter.state.filter { it.state }.forEach { selectedRatings.add(it.value) }
                }
                is TypeFilter -> {
                    filter.state.filter { it.state }.forEach { selectedTypes.add(it.value) }
                }
                is StatusFilter -> {
                    filter.state.filter { it.state }.forEach { selectedStatuses.add(it.value) }
                }
                is DemographyFilter -> {
                    filter.state.filter { it.state }.forEach { selectedDemographies.add(it.value) }
                }
                is SortFilter -> {
                    val selected = SORT_OPTIONS.getOrNull(filter.state?.index ?: -1)
                    if (selected != null && query.isBlank()) {
                        sortOption = listOf(SortOptionDto(selected.field, selected.order))
                    }
                }
                else -> {}
            }
        }

        val ratingsToUse = selectedRatings.ifEmpty { DEFAULT_CONTENT_RATINGS }

        val requestBody = SearchRequestDto(
            page = page,
            perPage = 24,
            q = query.trim().takeIf { it.isNotEmpty() },
            sort = sortOption,
            filter = SearchFilterDto(
                contentRating = FilterInDto(ratingsToUse),
                type = selectedTypes.takeIf { it.isNotEmpty() }?.let(::FilterInDto),
                status = selectedStatuses.takeIf { it.isNotEmpty() }?.let(::FilterInDto),
                demography = selectedDemographies.takeIf { it.isNotEmpty() }?.let(::FilterInDto),
            ),
        ).toJsonRequestBody()

        val result = client.post(
            url = "$API_URL/medias/search",
            fetch = Fetch.XHR,
            body = requestBody,
        ).parseAs<ApiResponseDto<List<SearchMediaDto>>>()

        val mangas = result.data.map { item ->
            SManga.create().apply {
                url = "/media/${item.id}"
                title = item.mainTitle?.title
                    ?: item.titles.first()
                thumbnail_url = item.coverUrl
            }
        }

        val hasNextPage = result.meta?.hasNextPage ?: mangas.isNotEmpty()
        return MangasPage(mangas, hasNextPage)
    }

    // =========================== Manga Details ============================

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val id = manga.url.substringAfter("/media/").trimEnd('/')

        return SMangaUpdate(
            manga = {
                if (fetchDetails) fetchMangaDetails(id) else manga
            },
            chapters = {
                if (fetchChapters) fetchChapterList(id) else chapters
            },
        )
    }

    private suspend fun fetchMangaDetails(id: String): SManga {
        val media = client.get("$API_URL/medias/$id", Fetch.XHR)
            .parseAs<ApiResponseDto<MediaDetailsDto>>()
            .data

        return SManga.create().apply {
            url = "/media/${media.id}"
            title = (
                media.titles.firstOrNull { it.isMainTitle }?.title
                    ?: media.titles.firstOrNull { it.language == "pt_br" }?.title
                    ?: media.titles.firstOrNull { it.language == "en" }?.title
                    ?: media.titles.maxByOrNull { it.priority }?.title
                )!!

            thumbnail_url = media.covers.firstOrNull { it.isMainCover }?.url
                ?: media.covers.firstOrNull()?.url

            author = media.staffs
                .filter { it.role.equals("AUTHOR", ignoreCase = true) }
                .joinToString { it.name }
                .takeIf { it.isNotBlank() }

            artist = media.staffs
                .filter { it.role.equals("ARTIST", ignoreCase = true) }
                .joinToString { it.name }
                .takeIf { it.isNotBlank() }

            genre = media.tags
                .filterNot { it.isSpoiler }
                .joinToString { formatTagName(it.key) }

            status = when (media.status.orEmpty()) {
                "FINISHED" -> SManga.COMPLETED
                "RELEASING" -> SManga.ONGOING
                "HIATUS" -> SManga.ON_HIATUS
                "CANCELLED" -> SManga.CANCELLED
                else -> SManga.UNKNOWN
            }

            val synopsisText = media.synopsis?.get("pt_br")?.takeIf { it.isNotBlank() }
                ?: media.synopsis?.get("en")?.takeIf { it.isNotBlank() }
                ?: media.synopsis?.values?.firstOrNull { !it.isNullOrBlank() }

            val altTitles = media.titles
                .filterNot { it.title == title }
                .map {
                    val langCode = it.language.substringBefore("_")
                    val languageName = Locale.forLanguageTag(langCode)
                        .getDisplayLanguage(Locale.forLanguageTag("pt-BR"))
                        .replaceFirstChar { c -> c.uppercase() }
                    "$languageName: ${it.title}"
                }

            description = MarkdownDescription.Builder()
                .description(synopsisText)
                .altTitles(altTitles)
                .build()
        }
    }

    // ============================== Chapters ==============================

    private suspend fun fetchChapterList(id: String): List<SChapter> {
        var page = 1
        val allRatings = ALL_CONTENT_RATINGS.joinToString(",")
        val chapters = buildList {
            do {
                val requestUrl = "$API_URL/medias/$id/chapters".toHttpUrl().newBuilder()
                    .addQueryParameter("page", page.toString())
                    .addQueryParameter("perPage", "100")
                    .addQueryParameter("contentRating", allRatings)
                    .build()

                val parsed = client.get(requestUrl, Fetch.XHR)
                    .parseAs<ApiResponseDto<List<ChapterDto>>>()

                addAll(
                    parsed.data
                        .filter { !it.isExternal && it.language.equals("pt_br", ignoreCase = true) }
                        .map {
                            SChapter.create().apply {
                                chapter_number = it.number
                                name = buildString {
                                    it.volume?.takeIf { v -> v.isNotBlank() }?.let { v -> append("Vol.$v ") }
                                    append("Cap.${it.number.toString().removeSuffix(".0")}")
                                    it.title?.trim()?.takeIf { t -> t.isNotBlank() }?.let { t -> append(" - $t") }
                                }
                                url = "/chapter/${it.id}/1"
                                scanlator = it.groups.joinToString { g -> g.name }
                                    .takeIf { s -> s.isNotBlank() }
                                    ?: it.uploader?.bestName?.let { u -> "@$u" }
                                    ?: "Sem grupo"
                                date_upload = Instant.tryParse(it.createdAt)
                            }
                        },
                )

                val hasNext = parsed.meta?.hasNextPage ?: false
                page++
            } while (hasNext)
        }

        return chapters.sortedByDescending { it.chapter_number }
    }

    // =============================== Pages ================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val id = chapter.url.substringAfter("/chapter/").substringBefore("/")
        val chapterDetails = client.get("$API_URL/chapters/$id", Fetch.XHR)
            .parseAs<ApiResponseDto<ChapterDetailsDto>>()
            .data

        return chapterDetails.pages.mapIndexed { index, item ->
            Page(index, imageUrl = item.url)
        }
    }

    // =============================== Filters ==============================

    override fun getFilterList(data: kotlinx.serialization.json.JsonElement?) = FilterList(
        Filter.Header("Filtros de busca"),
        SortFilter(),
        ContentRatingFilter(),
        TypeFilter(),
        StatusFilter(),
        DemographyFilter(),
    )

    // ============================= Utilities ==============================

    private fun formatTagName(key: String): String = TAG_TRANSLATIONS[key] ?: key.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

    companion object {
        private const val API_URL = "https://api.taiyo.moe"

        private val DEFAULT_CONTENT_RATINGS = listOf("NORMAL", "SUGGESTIVE", "NSFW")
        private val ALL_CONTENT_RATINGS = listOf("NORMAL", "SUGGESTIVE", "NSFW", "NSFL")

        private val TAG_TRANSLATIONS = mapOf(
            "ACTION" to "Ação",
            "ADVENTURE" to "Aventura",
            "COMEDY" to "Comédia",
            "DRAMA" to "Drama",
            "ECCHI" to "Ecchi",
            "FANTASY" to "Fantasia",
            "HENTAI" to "Hentai",
            "HORROR" to "Horror",
            "MAHOU_SHOUJO" to "Mahou Shoujo",
            "MECHA" to "Mecha",
            "MUSIC" to "Música",
            "MYSTERY" to "Mistério",
            "PSYCHOLOGICAL" to "Psicológico",
            "ROMANCE" to "Romance",
            "SCI_FI" to "Sci-fi",
            "SLICE_OF_LIFE" to "Slice of Life",
            "SPORTS" to "Esportes",
            "SUPERNATURAL" to "Sobrenatural",
            "THRILLER" to "Thriller",
            "LONG_STRIP" to "Webtoon",
            "FULL_COLOR" to "Colorido",
            "ISEKAI" to "Isekai",
            "REINCARNATION" to "Reencarnação",
            "TIME_MANIPULATION" to "Viagem no Tempo",
            "OFFICE" to "Escritório",
            "SCHOOL_LIFE" to "Vida Escolar",
            "MARTIAL_ARTS" to "Artes Marciais",
            "HAREM" to "Harém",
            "HISTORICAL" to "Histórico",
            "TRAGEDY" to "Tragédia",
        )
    }
}
