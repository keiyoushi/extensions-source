package eu.kanade.tachiyomi.extension.ja.kisslove

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.toMarkdown
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class PagedManga(
    val currentPage: Long,
    val items: List<Manga>,
    val totalItems: Long,
    val totalPages: Long,
)

@Serializable
class Manga(
    val artists: String?,
    val authors: String,
    val chapters: List<Chapter> = emptyList(),
    val cover: String,
    @SerialName("daily_views") val dailyViews: Long?,
    val description: String = "",
    val genres: String?,
    @SerialName("group_uploader") val groupUploader: Long?,
    val hidden: Int?,
    val id: Long,
    @SerialName("last_chapter") val lastChapter: Double,
    @SerialName("last_update") val lastUpdate: String?,
    @SerialName("m_status") val mStatus: Int,
    val name: String,
    @SerialName("other_name") val otherName: String,
    val released: Int?,
    val showads: Int?,
    val slug: String,
    val submitter: Long?,
    val total: Long?,
    @SerialName("trans_group") val transGroup: String,
    val views: Long,
    @SerialName("vote_count") val voteCount: Long?,
) {
    fun toSManga() = SManga.create().apply {
        url = this@Manga.slug
        title = this@Manga.name
        artist = this@Manga.artists
        author = this@Manga.authors
        description = Jsoup.parse(this@Manga.description).toMarkdown()
        altTitles = listOf(otherName)
        thumbnailUrl = this@Manga.cover
        genres = this@Manga.genres?.split(",")?.map { it.trim() }.orEmpty()
        status = if (mStatus == 1) SManga.Status.COMPLETED else SManga.Status.ONGOING
    }
}

@Serializable
class ListPagedManga(
    val currentPage: Long,
    val items: List<MangaEntry>,
    val totalItems: Long,
    val totalPages: Long,
)

@Serializable
class MangaEntry(
    val artists: String?,
    val authors: String,
    val cover: String,
    val description: String = "",
    val genres: List<String>?,
    val hidden: Int?,
    val id: Long,
    @SerialName("m_status") val mStatus: Int,
    val name: String,
    @SerialName("other_name") val otherName: String,
    val slug: String,
    @SerialName("trans_group") val transGroup: String,
) {
    fun toSManga() = SManga.create().apply {
        url = this@MangaEntry.slug
        title = this@MangaEntry.name
        artist = this@MangaEntry.artists
        author = this@MangaEntry.authors
        description = Jsoup.parse(this@MangaEntry.description).toMarkdown()
        altTitles = listOf(otherName)
        thumbnailUrl = this@MangaEntry.cover
        genres = this@MangaEntry.genres?.map { it.trim() }.orEmpty()
        status = if (mStatus == 1) SManga.Status.COMPLETED else SManga.Status.ONGOING
    }
}

@Serializable
class Chapter(
    val chapter: Double,
    val content: String = "",
    val hidden: Int?,
    val id: Long,
    @SerialName("last_update") val lastUpdate: String,
    val manga: String?,
    val name: String?,
    val showads: Int?,
    val submitter: Long?,
    val views: Long?,
) {
    fun toSChapter(slug: String) = SChapter.create().apply {
        url = "$id/$slug-chapter-$chapter"
        name = this@Chapter.name?.takeIf { it.isNotBlank() } ?: "Chapter $chapter"
        number = chapter
        dateUpload = Instant.tryParse(lastUpdate)
    }
}

@Serializable
class Genre(
    val name: String,
)
