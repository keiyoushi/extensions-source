package eu.kanade.tachiyomi.extension.de.mangatube

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

@Serializable
class Challenge(
    val tk: String,
    val d: Int,
)

@Serializable
class QuickSearchResponse(private val data: List<QuickSearchResponseData> = emptyList()) {
    val mangas get() = data.map { it.toSManga() }
}

@Serializable
class QuickSearchResponseData(
    private val title: String,
    private val url: String,
    private val cover: String,
) {
    fun toSManga() = SManga.create().apply {
        title = this@QuickSearchResponseData.title
        url = this@QuickSearchResponseData.url
        thumbnailUrl = cover
    }
}

@Serializable
class LatestUpdatesResponse(private val data: LatestUpdatesData) {
    val mangas get() = data.published.map { it.manga.toSManga() }.distinctBy { it.url }
}

@Serializable
class LatestUpdatesData(val published: List<LatestUpdatesEntry> = emptyList())

@Serializable
class LatestUpdatesEntry(val manga: LatestUpdatesManga)

@Serializable
class LatestUpdatesManga(
    private val title: String,
    private val cover: String,
    private val url: String,
) {
    fun toSManga() = SManga.create().apply {
        title = this@LatestUpdatesManga.title
        url = this@LatestUpdatesManga.url
        thumbnailUrl = cover
    }
}

@Serializable
class TopMangaResponse(private val data: TopMangaData) {
    val mangas get() = data.manga.map { it.toSManga() }
}

@Serializable
class TopMangaData(val manga: List<TopMangaEntry> = emptyList())

@Serializable
class TopMangaEntry(
    private val title: String,
    private val cover: String,
    private val url: String,
) {
    fun toSManga() = SManga.create().apply {
        title = this@TopMangaEntry.title
        url = this@TopMangaEntry.url
        thumbnailUrl = cover
    }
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
    fun toSManga() = SManga.create().apply {
        title = this@MangaDetailsManga.title
        url = this@MangaDetailsManga.url
        thumbnailUrl = cover
        description = this@MangaDetailsManga.description
        author = this@MangaDetailsManga.author.joinToString { it.name }
        artist = this@MangaDetailsManga.artist.joinToString { it.name }
        status = when (this@MangaDetailsManga.status) {
            0 -> SManga.Status.ONGOING
            1 -> SManga.Status.ON_HIATUS
            2 -> SManga.Status.LICENSED
            3 -> SManga.Status.CANCELLED
            4 -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
    }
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
    fun toSChapter(slug: String) = SChapter.create().apply {
        name = buildString {
            if (this@MangaChapter.volume > 0) {
                append("Vol. ")
                append(this@MangaChapter.volume.toString().removeSuffix(".0"))
                append(" ")
            }
            append("Ch. ")
            append(this@MangaChapter.number.toString().removeSuffix(".0"))
            if (subNumber > 0) {
                append(".")
                append(subNumber.toString().removeSuffix(".0"))
            }
            if (this@MangaChapter.name.isNotEmpty()) {
                append(" - ")
                append(this@MangaChapter.name)
            }
        }
        url = "/api/manga/$slug/chapter/$id"
        dateUpload = dateFormat.tryParseDateTime(publishedAt)
    }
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
