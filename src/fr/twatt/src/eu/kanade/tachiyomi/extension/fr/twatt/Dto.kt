package eu.kanade.tachiyomi.extension.fr.twatt

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

const val COVER_FRAGMENT = "cover"

private val NUMBER_TITLE = Regex("""(?:Chapitre|Episode) [\d.]+""")

private fun String.isData() = startsWith("data:")

private fun String.toImageUrl(baseUrl: String) = when {
    isData() -> "https://127.0.0.1/?" + substringAfter(':')
    startsWith("http") -> this
    else -> "$baseUrl$this"
}

@Serializable
class ProjectListDto(
    val projects: List<ProjectDto>,
)

@Serializable
class LatestDto(
    val chapters: List<LatestChapterDto>,
)

@Serializable
class LatestChapterDto(
    val project: ProjectDto,
)

@Serializable
class ProjectDto(
    val id: String,
    val type: String,
    val status: String,
    val readCount: Long,
    private val title: String,
    private val originalTitle: String?,
    private val genre: String,
    private val description: String?,
    private val coverImage: String?,
    private val publicRating: Double,
    private val publicRatingCount: Int,
) {
    val isNovel get() = type == "light-novel"

    fun matches(query: String) = listOfNotNull(title, originalTitle, description).any { it.contains(query, ignoreCase = true) }

    fun coverUrl(baseUrl: String) = coverImage!!.toImageUrl(baseUrl)

    fun toSManga(baseUrl: String) = SManga(
        url = "/serie/$id",
        title = title,
        altTitles = listOfNotNull(originalTitle?.takeUnless { it.isBlank() || it == title }),
        // A cover kept as data can weigh over 1 MB, too much for an address the app saves
        thumbnailUrl = coverImage?.let { if (it.isData()) "$baseUrl/api/series/$id#$COVER_FRAGMENT" else it.toImageUrl(baseUrl) },
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "paused" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = comicTypeLanguage(type),
        contentRating = if (genre == "Adulte") SManga.ContentRating.Adults else null,
        rating = if (publicRatingCount > 0) SManga.Rating.of(publicRating, max = 5, votes = publicRatingCount) else null,
        description = MarkdownDescription.Builder().description(description).build(),
        genres = listOf(genre, type.replaceFirstChar(Char::uppercase)),
        stats = SManga.Stats(views = readCount),
        initialized = true,
    )
}

@Serializable
class SeriesDto(
    val project: ProjectDto,
    private val mainTeam: TeamDto?,
    private val chapters: List<ChapterDto>,
) {
    fun toSChapterList() = chapters.map { it.toSChapter(mainTeam?.name) }
}

@Serializable
class TeamDto(
    val name: String,
)

@Serializable
class ChapterDto(
    private val id: String,
    private val number: Double,
    private val title: String?,
    private val accessType: String,
    private val freeAt: String?,
    private val readCount: Long,
    private val releasedAt: String,
) {
    fun toSChapter(team: String?) = SChapter(
        url = "/chapitre/$id",
        name = listOfNotNull(
            "Chapitre ${number.toString().removeSuffix(".0")}",
            title?.takeUnless { it.isBlank() || NUMBER_TITLE.matches(it) },
        ).joinToString(" - "),
        number = number,
        scanlators = listOfNotNull(team),
        dateUpload = Instant.tryParse(releasedAt),
        contentAccess = when {
            accessType == "normal" -> SChapter.ContentAccess.Open
            freeAt != null -> SChapter.ContentAccess.Scheduled(Instant.parse(freeAt))
            else -> SChapter.ContentAccess.Locked
        },
        stats = SChapter.Stats(views = readCount),
    )
}

@Serializable
class ReaderDto(
    val chapter: ReaderChapterDto,
)

@Serializable
class ReaderChapterDto(
    val projectId: String,
    private val images: List<String>,
) {
    fun toPages(baseUrl: String) = images.mapIndexed { index, image -> Page(index, imageUrl = image.toImageUrl(baseUrl)) }
}
