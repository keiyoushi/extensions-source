package eu.kanade.tachiyomi.extension.de.mangatube

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

@Serializable
class Challenge(
    @SerialName("tk") val token: String,
    @SerialName("d") val difficulty: Int,
)

@Serializable
class QuickSearchResponse(private val data: List<MangaDto> = emptyList()) {
    val mangas get() = data.map { it.toSManga() }
}

@Serializable
class LatestUpdatesResponse(private val data: LatestUpdatesData) {
    val mangas get() = data.published.map { it.manga.toSManga() }.distinctBy { it.url }
}

@Serializable
class LatestUpdatesData(val published: List<LatestUpdatesEntry> = emptyList())

@Serializable
class LatestUpdatesEntry(val manga: MangaDto)

@Serializable
class TopMangaResponse(private val data: TopMangaData) {
    val mangas get() = data.manga.map { it.toSManga() }
}

@Serializable
class TopMangaData(val manga: List<MangaDto> = emptyList())

@Serializable
class MangaDto(
    private val title: String,
    private val cover: String,
    private val url: String,
) {
    fun toSManga() = SManga(
        url = url,
        title = title,
        thumbnailUrl = cover,
    )
}

@Serializable
class MangaDetailsResponse(private val data: MangaDetailsData) {
    fun toSManga() = data.manga.toSManga()
}

@Serializable
class MangaDetailsData(val manga: MangaDetailsManga)

@Serializable
class MangaDetailsManga(
    private val title: String,
    private val description: String = "",
    private val cover: String,
    private val url: String,
    private val status: Int,
    private val author: List<MangaDetailsPerson> = emptyList(),
    private val artist: List<MangaDetailsPerson> = emptyList(),
) {
    fun toSManga() = SManga(
        url = url,
        title = title,
        thumbnailUrl = cover,
        artist = artist.joinToString { it.name },
        author = author.joinToString { it.name },
        status = when (status) {
            0 -> SManga.Status.ONGOING
            1 -> SManga.Status.ON_HIATUS
            2 -> SManga.Status.LICENSED
            3 -> SManga.Status.CANCELLED
            4 -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder().description(description).build(),
    )
}

@Serializable
class MangaDetailsPerson(val name: String)

@Serializable
class MangaChaptersResponse(private val data: MangaChaptersData) {
    fun toSChapters(slug: String): List<SChapter> = data.chapters.map { it.toSChapter(slug) }
}

@Serializable
class MangaChaptersData(val chapters: List<MangaChapter> = emptyList())

@Serializable
class MangaChapter(
    private val id: Long,
    private val number: Double,
    private val subNumber: Double,
    private val volume: Double,
    private val name: String = "",
    private val publishedAt: String = "",
) {
    fun toSChapter(slug: String) = SChapter(
        url = "/api/manga/$slug/chapter/$id",
        name = buildString {
            if (volume > 0) append("Vol. ", volume.toString().removeSuffix(".0"), " ")
            append("Ch. ", number.toString().removeSuffix(".0"))
            if (subNumber > 0) append(".", subNumber.toString().removeSuffix(".0"))
            if (name.isNotEmpty()) append(" - ", name)
        },
        dateUpload = dateFormat.tryParseDateTime(publishedAt),
    )
}

@Serializable
class ChapterDetailsResponse(private val data: ChapterDetailsData) {
    val pages get() = data.chapter.pages
}

@Serializable
class ChapterDetailsData(val chapter: ChapterDetails)

@Serializable
class ChapterDetails(val pages: List<ChapterPage> = emptyList())

@Serializable
class ChapterPage(
    private val url: String = "",
    @SerialName("alt_source") private val altSource: String = "",
    val page: Int,
) {
    val imageUrl get() = url.ifEmpty { altSource }
}
