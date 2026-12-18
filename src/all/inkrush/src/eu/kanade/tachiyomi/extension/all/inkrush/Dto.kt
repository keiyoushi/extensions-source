package eu.kanade.tachiyomi.extension.all.inkrush

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class ChapterListDto(
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val id: String,
    private val name: String,
    private val number: Float,
    private val scanlator: String?,
    private val uploadedAt: Long?,
) {
    fun toSChapter() = SChapter(
        url = id,
        name = name,
        chapterNumber = number,
        scanlators = listOfNotNull(scanlator),
        dateUpload = uploadedAt ?: 0L,
    )
}

@Serializable
class ReaderDto(
    val pages: List<String>,
    val title: ReaderTitleDto,
)

@Serializable
class ReaderTitleDto(
    val mangaId: String,
)

@Serializable
class RelatedDto(
    val items: List<RelatedItemDto>,
)

@Serializable
class RelatedItemDto(
    private val id: String,
    private val title: String,
    private val coverUrl: String?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = id,
        title = title,
        thumbnailUrl = coverUrl?.let { baseUrl.toHttpUrl().resolve(it)!!.toString() },
    )
}
