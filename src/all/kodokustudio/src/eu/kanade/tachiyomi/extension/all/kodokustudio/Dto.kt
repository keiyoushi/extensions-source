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
    private val description: String?,
    private val coverUrl: String?,
) {
    fun toSManga(languageCode: String) = SManga(
        url = "$slug/$languageCode",
        title = "$title [${languageCode.uppercase()}]",
        thumbnailUrl = coverUrl,
        language = languageCode,
        description = description,
        status = SManga.Status.UNKNOWN,
    )
}

@Serializable
class ChapterEntryDto(
    val chapterNumber: String,
    val languageCode: String,
    val available: Boolean = false,
    private val uploadedAt: String?,
    private val availableAt: String?,
) {
    fun toSChapter() = SChapter(
        url = "$chapterNumber/$languageCode",
        name = "Chapter $chapterNumber",
        number = chapterNumber.toDoubleOrNull() ?: Double.NaN,
        contentAccess = if (available) SChapter.ContentAccess.Open else SChapter.ContentAccess.Locked,
        dateUpload = Instant.tryParse(availableAt ?: uploadedAt ?: ""),
    )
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
