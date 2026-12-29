package eu.kanade.tachiyomi.extension.vi.vietmanhwa

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import kotlinx.serialization.Serializable

@Serializable
class ListDto(
    private val manga: List<MangaDto>,
    private val currentPage: Int,
    private val totalPages: Int,
) {
    fun toMangasPage() = MangasPage(manga.map { it.toSManga() }, currentPage < totalPages)
}

@Serializable
class AuthorDto(
    private val mangas: List<MangaDto>,
) {
    fun toMangasPage() = MangasPage(mangas.map { it.toSManga() }, false)
}

@Serializable
class MangaDto(
    private val slug: String,
    private val title: String,
    private val poster: String?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = poster,
    )
}

@Serializable
class DetailsDto(
    private val manga: MangaDetailsDto,
    private val chapters: List<ChapterDto>,
    private val genreDisplayMap: Map<String, String>,
) {
    fun toSManga(slug: String) = manga.toSManga(slug, genreDisplayMap)

    fun toSChapterList(slug: String) = chapters.map { it.toSChapter(slug, manga.translatorNames) }
}

@Serializable
class MangaDetailsDto(
    private val title: String,
    private val alternateTitle: String?,
    private val description: String?,
    private val poster: String?,
    private val genres: List<String> = emptyList(),
    private val authorNames: List<String> = emptyList(),
    private val author: String?,
    val translatorNames: List<String> = emptyList(),
    private val translationTeam: String?,
    private val doujinshiNames: List<String> = emptyList(),
    private val characterNames: List<String> = emptyList(),
    private val userStatus: Int?,
    private val status: Int?,
    private val contentCategory: String?,
    private val viewNumber: Long?,
    private val likeNumber: Long?,
    private val followNumber: Long?,
    private val code: Long?,
) {
    fun toSManga(slug: String, genreNames: Map<String, String>): SManga {
        val genreNamesList = genres.map { genreNames[it] ?: it }
        val status = when {
            userStatus == 1 -> SManga.Status.COMPLETED
            this.status == 2 -> SManga.Status.COMPLETED
            this.status == 3 -> SManga.Status.ON_HIATUS
            userStatus == 0 || this.status == 1 -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        }
        // Several names are joined with "|", and some just repeat the title
        return SManga(
            url = slug,
            title = title,
            altTitles = alternateTitle
                ?.split('|')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && it != title }
                .orEmpty(),
            thumbnailUrl = poster,
            author = authorNames.joinToString().ifEmpty { this.author?.takeIf { it.isNotBlank() } },
            status = status,
            originalLanguage = comicTypeLanguage(contentCategory) ?: genreNamesList.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = SManga.ContentRating.Adults,
            description = MarkdownDescription.Builder()
                .description(description)
                .build(),
            genres = genreNamesList,
            stats = SManga.Stats(
                views = viewNumber,
                likes = likeNumber,
                followers = followNumber,
            ),
            extraInfo = listOfNotNull(
                SManga.ExtraInfo("Doujinshi", doujinshiNames),
                SManga.ExtraInfo("Nhân vật", characterNames),
                SManga.ExtraInfo("Dịch giả", translatorNames),
                translationTeam?.takeIf { it.isNotBlank() }?.let { SManga.ExtraInfo("Nhóm dịch", it) },
                code?.let { SManga.ExtraInfo("Mã truyện", it.toString()) },
            ),
        )
    }
}

@Serializable
class ChapterDto(
    private val title: String,
    private val slug: String,
    private val publishedAt: Long?,
    private val chapterNumber: Double?,
    private val viewNumber: Long?,
    private val likeNumber: Long?,
) {
    fun toSChapter(mangaSlug: String, scanlators: List<String>) = SChapter(
        url = "$mangaSlug/$slug",
        name = title,
        number = chapterNumber ?: Double.NaN,
        scanlators = scanlators.filter { it.isNotBlank() },
        dateUpload = publishedAt ?: 0L,
        stats = SChapter.Stats(
            views = viewNumber,
            likes = likeNumber,
        ),
    )
}

@Serializable
class ReaderDto(
    private val chapter: ReaderChapterDto,
) {
    fun toPageList() = chapter.toPageList()
}

@Serializable
class ReaderChapterDto(
    private val contentUrls: List<String>,
) {
    fun toPageList() = contentUrls.mapIndexed { i, url -> Page(i, imageUrl = url) }
}

@Serializable
class GenresDto(
    val genres: List<GenreDto>,
)

@Serializable
class GenreDto(
    val slug: String,
    val name: String,
)
