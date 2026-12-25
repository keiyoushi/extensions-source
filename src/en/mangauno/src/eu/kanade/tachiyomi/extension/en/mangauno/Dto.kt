package eu.kanade.tachiyomi.extension.en.mangauno

import eu.kanade.tachiyomi.extension.en.mangauno.Mangauno.Companion.IMG_API_URL
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.parser.Parser
import kotlin.time.Instant

@Serializable
class ListResponse(
    private val data: List<MangaDto>,
) {
    fun toSMangaList(useEnglish: Boolean): List<SManga> = data.map { it.toSManga(useEnglish) }
}

@Serializable
class MangaDto(
    private val slug: String,
    @SerialName("english_title") private val englishTitle: String?,
    @SerialName("japanese_title") private val japaneseTitle: String?,
    private val title: String,
    private val cover: String?,
) {
    fun toSManga(useEnglish: Boolean): SManga {
        val shownTitle = if (useEnglish) {
            englishTitle?.ifEmpty { null } ?: title
        } else {
            japaneseTitle?.ifEmpty { null } ?: title
        }

        return SManga(
            url = slug,
            title = shownTitle,
            thumbnailUrl = cover?.let { "$IMG_API_URL$it" },
        )
    }
}

@Serializable
class DetailsResponse(
    private val manga: MangaDetailsDto,
    private val chapters: List<ChapterDto>,
) {
    fun toSManga(useEnglish: Boolean) = manga.toSManga(useEnglish)
    fun toSChapterList() = chapters.map { it.toSChapter(manga.slug) }
}

@Serializable
class MangaDetailsDto(
    val slug: String,
    @SerialName("english_title") private val englishTitle: String?,
    @SerialName("japanese_title") private val japaneseTitle: String?,
    private val title: String,
    private val cover: String?,
    private val synopsis: String?,
    private val author: String?,
    private val artist: String?,
    private val genres: String?,
    private val tags: String?,
    private val status: String?,
    private val type: String?,
    @SerialName("anilist_id") private val anilistId: Long?,
    @SerialName("mal_id") private val malId: Long?,
    @SerialName("mangadex_id") private val mangadexId: String?,
) {
    fun toSManga(useEnglish: Boolean): SManga {
        val shownTitle = if (useEnglish) {
            englishTitle?.ifEmpty { null } ?: title
        } else {
            japaneseTitle?.ifEmpty { null } ?: title
        }
        val parsedGenres = genres?.parseAs<List<String>>() ?: emptyList()
        val parsedTags = tags?.parseAs<List<String>>() ?: emptyList()
        val typeName = type?.replaceFirstChar { it.uppercase() }
        return SManga(
            url = slug,
            title = shownTitle,
            altTitles = listOfNotNull(title, englishTitle, japaneseTitle).filter { it != shownTitle },
            thumbnailUrl = cover?.let { "$IMG_API_URL$it" },
            artist = artist?.replace(" & ", ", "),
            author = author?.replace(" & ", ", "),
            status = when (status?.lowercase()) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus" -> SManga.Status.ON_HIATUS
                "cancelled" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = comicTypeLanguage(type),
            description = MarkdownDescription.Builder()
                .description(synopsis)
                .build(),
            genres = (listOfNotNull(typeName) + parsedGenres + parsedTags).filter { it.isNotEmpty() },
            externalLinks = listOf(
                SManga.ExternalLink("AniList", anilistId?.let { "https://anilist.co/manga/$it" }),
                SManga.ExternalLink("MyAnimeList", malId?.let { "https://myanimelist.net/manga/$it" }),
                SManga.ExternalLink("MangaDex", mangadexId?.let { "https://mangadex.org/title/$it" }),
            ),
            trackers = SManga.Trackers(
                aniList = anilistId?.toString(),
                myAnimeList = malId?.toString(),
            ),
        )
    }
}

@Serializable
class ChapterDto(
    private val id: Int,
    @SerialName("chapter_number") private val chapterNumber: String?,
    private val volume: Int?,
    private val title: String?,
    private val source: String?,
    @SerialName("source_group_name") private val sourceGroupName: String?,
    @SerialName("published_at") private val publishedAt: String?,
) {
    fun toSChapter(mangaSlug: String): SChapter {
        val chStr = chapterNumber?.toFloatOrNull()?.toString()?.removeSuffix(".0")?.let { "Ch. $it" }
        val volStr = volume?.let { "Vol. $it" }
        val unescapedTitle = title?.let { Parser.unescapeEntities(it, true).trim() }
        val parts = listOfNotNull(chStr, volStr, unescapedTitle).filter { it.isNotEmpty() }

        return SChapter(
            url = "$mangaSlug/$id",
            name = parts.joinToString(" — ").ifEmpty { "Chapter" },
            volume = volume,
            number = chapterNumber?.toDoubleOrNull() ?: Double.NaN,
            scanlators = listOfNotNull(sourceGroupName ?: source),
            dateUpload = Instant.tryParse(publishedAt),
        )
    }
}

@Serializable
class PageListResponse(
    val chapter: PageListChapterDto,
)

@Serializable
class PageListChapterDto(
    @SerialName("page_count") val pageCount: Int,
)

@Serializable
class FacetsDto(
    val genres: List<FacetDto> = emptyList(),
    val tags: List<FacetDto> = emptyList(),
)

@Serializable
class FacetDto(
    val name: String,
)
