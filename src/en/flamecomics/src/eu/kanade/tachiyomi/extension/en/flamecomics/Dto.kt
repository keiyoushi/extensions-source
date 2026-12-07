package eu.kanade.tachiyomi.extension.en.flamecomics

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup

@Serializable
class BuildIdDto(
    val buildId: String,
)

@Serializable
class NextDataDto<T>(
    val pageProps: T,
)

@Serializable
class BrowseDto(
    val series: List<SeriesDto>,
)

@Serializable
class LatestDto(
    val allSeries: List<SeriesDto>,
)

@Serializable
class SeriesPageDto(
    val series: SeriesDto,
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterPageDto(
    val chapter: ChapterImagesDto,
)

@Serializable
class SeriesDto(
    val title: String,
    private val altTitles: List<String>?,
    private val description: String?,
    private val cover: String,
    private val type: String,
    private val tags: List<String>?,
    private val author: List<String>?,
    private val artist: List<String>?,
    private val status: String,
    @SerialName("series_id") private val seriesId: Int?,
    @SerialName("last_edit") private val lastEdit: Long,
    val popularityRank: Int?,
) {
    fun toSManga(): SManga? = seriesId?.let(::toSManga)

    private fun toSManga(id: Int) = SManga.create().apply {
        url = "/series/$id"
        title = this@SeriesDto.title
        thumbnailUrl = imagesUrl(id).apply {
            addPathSegment(cover)
            addQueryParameter(lastEdit.toString(), null)
            fragment(THUMBNAIL_FRAGMENT)
        }.build().toString()
    }

    fun toSMangaDetails() = toSManga(seriesId!!).apply {
        val synopsis = this@SeriesDto.description
            ?.let { Jsoup.parseBodyFragment(it).wholeText() }
            .orEmpty()
        val altNames = this@SeriesDto.altTitles.orEmpty()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        description = buildString {
            append(synopsis)
            if (altNames.isNotEmpty()) {
                if (isNotEmpty()) append("\n\n")
                append("Alternative Names:")
                altNames.forEach { name -> append("\n- $name") }
            }
        }.takeIf { it.isNotEmpty() }

        genre = (listOf(type) + tags.orEmpty()).distinct().joinToString()
        author = this@SeriesDto.author?.joinToString()
        artist = this@SeriesDto.artist?.joinToString()
        status = when (this@SeriesDto.status.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "dropped" -> SManga.Status.CANCELLED
            "hiatus" -> SManga.Status.ON_HIATUS
            "completed" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class ChapterDto(
    private val chapter: Double,
    private val title: String?,
    @SerialName("release_date") private val releaseDate: Long,
    @SerialName("series_id") private val seriesId: Int,
    private val token: String,
) {
    fun toSChapter() = SChapter.create().apply {
        url = "/series/$seriesId/$token"
        chapterNumber = chapter.toFloat()
        dateUpload = releaseDate * 1000
        name = buildString {
            append("Chapter ${chapter.toString().removeSuffix(".0")}")
            if (!this@ChapterDto.title.isNullOrBlank()) {
                append(" - ${this@ChapterDto.title}")
            }
        }
    }
}

@Serializable
class ChapterImagesDto(
    @SerialName("release_date") private val releaseDate: Long,
    @SerialName("series_id") private val seriesId: Int,
    private val token: String,
    private val images: Map<String, ImageDto>,
) {
    fun toPages() = images.values.mapIndexed { index, image ->
        Page(
            index,
            imageUrl = imagesUrl(seriesId).apply {
                addPathSegment(token)
                addPathSegment(image.name)
                addQueryParameter(releaseDate.toString(), null)
            }.build().toString(),
        )
    }
}

@Serializable
class ImageDto(
    val name: String,
)

private fun imagesUrl(seriesId: Int): HttpUrl.Builder = "https://cdn.flamecomics.xyz/uploads/images/series".toHttpUrl().newBuilder()
    .addPathSegment(seriesId.toString())
