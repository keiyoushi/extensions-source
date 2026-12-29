package eu.kanade.tachiyomi.extension.en.atsumaru

import eu.kanade.tachiyomi.source.model.Filter
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseCount
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.ZoneOffset
import kotlin.time.Instant
import kotlin.time.toJavaInstant

@Serializable
class BrowseMangaDto(
    val items: List<MangaDto>,
)

@Serializable
class MangaObjectDto(
    val mangaPage: MangaPageDto,
)

@Serializable
class SearchResultsDto(
    val page: Int,
    val found: Int,
    val hits: List<SearchMangaDto>,
    @SerialName("request_params") val requestParams: RequestParamsDto,
) {
    fun hasNextPage(): Boolean = page * requestParams.perPage < found

    @Serializable
    class SearchMangaDto(
        val document: MangaDto,
    )

    @Serializable
    class RequestParamsDto(
        @SerialName("per_page") val perPage: Int,
    )
}

@Serializable
class MangaDto(
    val id: String,
    val title: String,
    // Browse and related entries carry largeImage, search documents only posterMedium
    private val largeImage: String?,
    private val posterMedium: String?,
    val medium: String?,
) {
    fun toSManga(baseUrl: String): SManga = SManga(
        url = id,
        title = title,
        thumbnailUrl = (largeImage ?: posterMedium?.replace("-medium.", "-large."))?.let { cdnUrl(baseUrl, it) },
    )
}

@Serializable
class MangaPageDto(
    private val id: String,
    private val title: String,
    private val poster: PosterDto,
    private val authors: List<AuthorDto>,
    private val synopsis: String?,
    private val genres: List<NameDto>,
    private val tags: List<NameDto>,
    private val released: Long?,
    private val status: String?,
    private val type: String?,
    private val views: String?,
    private val otherNames: List<String>,
    private val avgRating: Float?,
    val scanlators: List<ScanlatorDto>,
    private val anilistId: String?,
    private val malId: String?,
    private val mangaUpdatesId: String?,
    private val mangaBakaId: String?,
    private val kitsuId: String?,
    private val annId: String?,
    private val apId: String?,
    private val kenmeiUrl: String?,
    private val relations: List<RelationDto>?,
    private val recommendations: List<MangaDto>?,
    private val similarManga: List<MangaDto>?,
) {
    fun toSManga(baseUrl: String): SManga = SManga(
        url = id,
        title = title,
        altTitles = otherNames.filter { it != title },
        thumbnailUrl = cdnUrl(baseUrl, poster.largeImage),
        artist = authors.filter { it.type == "Artist" }.joinToString { it.name }.ifEmpty { null },
        author = authors.filter { it.type != "Artist" }.joinToString { it.name }.ifEmpty { null },
        status = when (status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "canceled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = comicTypeLanguage(type),
        rating = SManga.Rating.of(avgRating?.takeIf { it > 0 }, max = 10),
        description = MarkdownDescription.Builder()
            .markdown(synopsis)
            .links(
                relations.orEmpty().filter { it.manga.medium != "Novel" }
                    .map { "${it.typeName()}: ${it.manga.title}" to "$baseUrl/manga/${it.manga.id}" },
                label = "Related",
            )
            .build(),
        genres = buildList {
            // The site's data spells Manhwa "Manwha"
            type?.let { add(if (it == "Manwha") "Manhwa" else it) }
            genres.mapTo(this) { it.name }
            tags.mapTo(this) { it.name }
        }.distinct(),
        externalLinks = listOf(
            SManga.ExternalLink("AniList", anilistId?.let { "https://anilist.co/manga/$it" }),
            SManga.ExternalLink("MyAnimeList", malId?.let { "https://myanimelist.net/manga/$it" }),
            SManga.ExternalLink("MangaUpdates", mangaUpdatesId?.let { "https://www.mangaupdates.com/series/$it" }),
            SManga.ExternalLink("MangaBaka", mangaBakaId?.let { "https://mangabaka.org/$it" }),
            SManga.ExternalLink("Kitsu", kitsuId?.let { "https://kitsu.app/manga/$it" }),
            SManga.ExternalLink("AnimeNewsNetwork", annId?.let { "https://www.animenewsnetwork.com/encyclopedia/manga.php?id=$it" }),
            SManga.ExternalLink("AnimePlanet", apId?.let { "https://www.anime-planet.com/manga/$it" }),
            SManga.ExternalLink("Kenmei", kenmeiUrl),
        ),
        extraInfo = listOf(
            SManga.ExtraInfo("Year", released?.takeIf { it > 0 }?.let { Instant.fromEpochMilliseconds(it).toJavaInstant().atZone(ZoneOffset.UTC).year.toString() }),
        ),
        trackers = SManga.Trackers(
            aniList = anilistId,
            kitsu = kitsuId,
            mangaBaka = mangaBakaId,
            mangaUpdates = mangaUpdatesId?.toLongOrNull(36)?.toString(),
            myAnimeList = malId,
            animePlanet = apId,
        ),
        stats = SManga.Stats(views = views?.parseCount()),
    )

    fun relatedManga(baseUrl: String): List<SManga> = (relations.orEmpty().map { it.manga } + recommendations.orEmpty() + similarManga.orEmpty())
        .filter { it.medium != "Novel" }
        .map { it.toSManga(baseUrl) }
        .distinctBy { it.url }

    @Serializable
    class PosterDto(
        val largeImage: String,
    )

    @Serializable
    class AuthorDto(
        val name: String,
        val type: String?,
    )

    @Serializable
    class NameDto(
        val name: String,
    )

    @Serializable
    class RelationDto(
        private val type: String,
        val manga: MangaDto,
    ) {
        fun typeName(): String = type.replace(CAMEL_CASE_REGEX, " ")
    }

    @Serializable
    class ScanlatorDto(
        val id: String,
        val name: String,
        val score: Int,
    )
}

internal fun cdnUrl(baseUrl: String, path: String): String? {
    val base = baseUrl.toHttpUrl()
    return base.newBuilder().host("cdn.${base.host}").encodedPath("/static/").build().resolve(path)?.toString()
}

private val CAMEL_CASE_REGEX = Regex("""(?<=[a-z])(?=[A-Z])""")

@Serializable
class AllChaptersDto(
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    val id: String,
    val number: Double,
    private val title: String,
    val scanlationMangaId: String?,
    @SerialName("createdAt") private val date: JsonElement?,
) {
    fun dateUploadMillis(): Long = when (date) {
        is JsonPrimitive -> date.longOrNull ?: Instant.tryParse(date.content)
        else -> 0L
    }

    fun toSChapter(slug: String, scanlatorName: String? = null): SChapter = SChapter(
        url = "$slug/$id",
        name = title,
        number = number,
        scanlators = listOfNotNull(scanlatorName),
        dateUpload = dateUploadMillis(),
    )
}

@Serializable
class PageObjectDto(
    val readChapter: PageDto,
)

@Serializable
class PageDto(
    val pages: List<PageDataDto>,
)

@Serializable
class PageDataDto(
    val image: String,
)

@Serializable
class FilterData(
    private val genres: List<FilterDto>?,
    private val tags: List<FilterDto>?,
    private val types: List<FilterDto>?,
    private val statuses: List<FilterDto>?,
) {
    fun getFilterList(excludedGenreIds: Set<String>) = buildList {
        genres?.let { genres ->
            add(
                GenreFilter(
                    genres.map {
                        val state = if (it.id in excludedGenreIds) Filter.TriState.STATE_EXCLUDE else Filter.TriState.STATE_IGNORE
                        TriStateOption(it.name, it.id, state)
                    },
                ),
            )
        }
        tags?.let { tags ->
            val letters = tags.sortedBy { it.name }
                .groupBy { tag -> tag.name.firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' }?.toString() ?: "0-9" }
                .map { (letter, letterTags) -> TagLetterFilter(letter, letterTags.map { TriStateOption(it.name, it.id) }) }
            add(TagFilters(letters))
        }
        types?.let { add(TypeFilter(it.map { type -> CheckBoxOption(type.name, type.id) })) }
        statuses?.let { add(StatusFilter(it.map { status -> CheckBoxOption(status.name, status.id) })) }
    }
}

@Serializable
class FilterDto(
    val id: String,
    val name: String,
)
