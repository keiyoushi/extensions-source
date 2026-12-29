package eu.kanade.tachiyomi.extension.ja.bookwalkerjp

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.Serializable

@Serializable
class DetailsResponse(
    private val authors: List<Author>?,
    private val companyName: String?,
    private val copyRightString: String?,
    private val productExplanationShort: String?,
    private val productExplanationDetails: String?,
    private val coverImageUrl: String?,
    private val labelName: String?,
    val seriesId: Int,
    private val seriesName: String,
    private val seriesNameKana: String?,
) {
    fun toSManga() = SManga.create().apply {
        url = seriesId.toString()
        title = seriesName
        author = authors?.joinToString { it.authorName }
        description = MarkdownDescription.Builder()
            .description(productExplanationShort)
            .description(productExplanationDetails)
            .description(copyRightString)
            .build()
        altTitles = listOfNotNull(seriesNameKana)
        extraInfo = listOf(
            SManga.ExtraInfo("Publisher", companyName),
            SManga.ExtraInfo("Label", labelName),
        )
        thumbnailUrl = coverImageUrl
    }
}

@Serializable
class Author(
    val authorName: String,
)

@Serializable
class LibraryResponse(
    val holdBookList: HoldBookList,
)

@Serializable
class HoldBookList(
    val entities: List<Entity>,
    val totalPage: Int,
)

@Serializable
class Entity(
    private val seriesId: Int,
    private val seriesName: String,
    private val imageUrl: String?,
) {
    fun toSManga() = SManga.create().apply {
        url = seriesId.toString()
        title = seriesName
        thumbnailUrl = imageUrl?.getHiResCoverFromLegacyUrl()
    }
}
