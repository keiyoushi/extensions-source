package eu.kanade.tachiyomi.extension.id.keikomik

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ListDto(
    val data: List<ComicDto>,
    val hasNextPage: Boolean,
)

@Serializable
class ComicDto(
    private val slug: String,
    private val name: String,
    private val image: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = "/komik/$slug"
        title = name
        thumbnailUrl = image
    }
}

@Serializable
class SeriesPageDto(
    private val item: SeriesDto,
    private val komikList: List<ChapterDto>,
) {
    fun toSManga() = item.toSManga()

    fun toSChapters() = komikList.map { it.toSChapter(item.slug) }
}

@Serializable
class SeriesDto(
    val slug: String,
    private val name: String,
    private val name2: String? = null,
    private val image: String? = null,
    private val author: String? = null,
    private val description: String? = null,
    private val status: String? = null,
    private val type: String? = null,
    private val rilis: String? = null,
    private val rate: Double? = null,
    private val genre: List<String> = emptyList(),
    private val themes: List<String> = emptyList(),
    private val demographic: List<String> = emptyList(),
) {
    fun toSManga() = SManga.create().apply {
        url = "/komik/$slug"
        title = name
        thumbnailUrl = image
        author = this@SeriesDto.author?.takeUnless { it.isBlank() }
        genres = (this@SeriesDto.genre + themes + demographic).distinct()
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (this@SeriesDto.status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        rating = SManga.Rating.of(rate, max = 10)
        altTitles = name2?.split(",").orEmpty()
        description = MarkdownDescription.Builder()
            .info(type, rilis)
            .description(this@SeriesDto.description)
            .build()
    }
}

@Serializable
class ChapterDto(
    private val id: Double,
    @SerialName("CreateAt") private val createAt: Long? = null,
) {
    fun toSChapter(slug: String) = SChapter.create().apply {
        val number = id.toString().removeSuffix(".0")
        url = "/chapter/$slug-chapter-$number"
        name = "Chapter $number"
        chapterNumber = id.toFloat()
        dateUpload = createAt ?: 0L
    }
}

@Serializable
class ChapterPageDto(
    val subItem: ChapterImagesDto,
)

@Serializable
class ChapterImagesDto(
    val img: List<String> = emptyList(),
)
