package eu.kanade.tachiyomi.extension.all.zazhimi

import keiyoushi.source.model.Page
import keiyoushi.source.model.SManga
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.parseAs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// past the last page, new is "" instead of a list
@Serializable
class IndexResponse(
    private val status: String,
    private val new: JsonElement,
) {
    val magazines get() = if (status == "100") emptyList() else new.parseAs<List<MagazineItem>>()
}

@Serializable
class MagazineResponse(
    val magazine: List<MagazineItem>,
)

@Serializable
class ShowResponse(
    val content: List<ShowItem>,
)

@Serializable
class BrandResponse(
    val brand: List<BrandItem>,
)

@Serializable
class BrandItem(
    val magId: String,
    val magName: String,
)

@Serializable
class MagazineItem(
    private val magId: String,
    private val magName: String,
    private val magCover: String?,
    private val magDate: String?,
) {
    // search.php has no cover; magDate is the image folder of the first page
    fun toSManga(thumbnailBaseUrl: String) = SManga(
        url = "/show.php?a=$magId",
        title = magName,
        thumbnailUrl = magCover ?: magDate?.let { "$thumbnailBaseUrl/${it}001.jpg" },
        updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
    )
}

@Serializable
class ShowItem(
    val magName: String,
    val magPic: String,
    val typeName: String?,
) {
    fun toPage(i: Int) = Page(i, imageUrl = magPic)
}
