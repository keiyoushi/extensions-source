package eu.kanade.tachiyomi.extension.ja.cycomi

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
class Data<T>(
    val data: T,
)

@Serializable
class MangaResponse(
    val titles: List<TitleList>,
)

@Serializable
class TitleList(
    private val titleId: Int,
    private val titleName: String,
    private val image: String,
) {
    fun toSManga(): SManga = SManga.create().apply {
        url = titleId.toString()
        title = titleName
        thumbnailUrl = image
    }
}

@Serializable
class DetailsResponse(
    private val author: String?,
    private val body: String?,
    private val image: String?,
    private val titleId: Int,
    private val titleName: String,
    private val serialType: String?,
) {
    fun toSManga(): SManga = SManga.create().apply {
        url = titleId.toString()
        title = titleName
        author = this@DetailsResponse.author
        description = body
        thumbnailUrl = image
        status = if (serialType == "end" || serialType == "shot") SManga.Status.COMPLETED else SManga.Status.ONGOING
    }
}

@Serializable
class ChapterListResponse(
    val id: Int,
    private val titleId: Int,
    private val name: String,
    private val subName: String?,
    private val startAt: Long?,
) {
    fun toSChapter(isLocked: Boolean): SChapter = SChapter.create().apply {
        url = id.toString()
        val lockPrefix = if (isLocked) "🔒 " else ""
        val sub = if (subName.isNullOrEmpty()) "" else " - $subName"
        name = "$lockPrefix${this@ChapterListResponse.name}$sub"
        dateUpload = startAt ?: 0L
        memo = buildJsonObject {
            put("titleId", titleId)
        }
    }
}

@Serializable
class StatusResponse(
    val id: Int,
    private val isFreeCampaign: Boolean?,
    private val purchaseUseCoin: Int?,
    private val rentalUseCoin: Int?,
    private val rentalExpirationAt: Long?,
) {
    val isLocked: Boolean
        get() = isFreeCampaign == false && (purchaseUseCoin != 0 || rentalUseCoin != 0) && rentalExpirationAt == null
}

@Serializable
class ViewerResponse(
    val pages: List<ViewerPages>,
)

@Serializable
class ViewerPages(
    val image: String,
    val pageNumber: Int,
)

@Suppress("unused")
@Serializable
class ViewerRequestBody(
    val titleId: Int,
    val chapterId: Int,
)
