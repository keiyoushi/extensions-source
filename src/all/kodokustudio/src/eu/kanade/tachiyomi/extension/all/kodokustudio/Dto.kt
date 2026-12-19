package eu.kanade.tachiyomi.extension.all.kodokustudio

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesDto(
    val slug: String,
    private val title: String,
    private val description: String? = null,
    private val coverUrl: String? = null,
) {
    fun toSManga(languageCode: String) = SManga.create().apply {
        url = "$slug/$languageCode"
        title = "${this@SeriesDto.title} [${languageCode.uppercase()}]"
        thumbnailUrl = coverUrl
        language = languageCode
        description = this@SeriesDto.description
        status = SManga.Status.ONGOING
    }
}

@Serializable
class ChapterEntryDto(
    val chapterNumber: String,
    val languageCode: String,
    val available: Boolean = false,
    private val uploadedAt: String? = null,
    private val availableAt: String? = null,
) {
    fun toSChapter() = SChapter.create().apply {
        url = "${this@ChapterEntryDto.chapterNumber}/$languageCode"
        name = "${if (available) "" else "🔒 "}Chapter ${this@ChapterEntryDto.chapterNumber}"
        chapterNumber = this@ChapterEntryDto.chapterNumber.toFloatOrNull() ?: 0f
        dateUpload = Instant.tryParse(availableAt ?: uploadedAt ?: "")
    }
}

@Serializable
class ChapterDetailDto(
    private val images: List<ImageDto> = emptyList(),
) {
    fun toPages() = images.sortedBy { it.sequence }
        .mapIndexed { index, image -> Page(index, imageUrl = image.url) }
}

@Serializable
class ImageDto(
    val sequence: Int = 0,
    val url: String,
)
