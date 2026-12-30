package eu.kanade.tachiyomi.extension.en.batcave

import keiyoushi.utils.readIntBigEndian
import keiyoushi.utils.sha256
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
class XFilters(
    @SerialName("filter_items") val filterItems: XFilterItems,
)

@Serializable
class XFilterItems(
    @SerialName("p") val publisher: XFilterItem,
    @SerialName("g") val genre: XFilterItem,
    @SerialName("adult") val ageRating: XFilterItem,
)

@Serializable
class XFilterItem(
    val values: List<FilterValue>,
)

@Serializable
class FilterValue(
    val id: Int,
    val value: String,
)

@Serializable
class Chapters(
    @SerialName("news_id") val comicId: Int,
    val chapters: List<Chapter>,
    val xhash: String = "",
)

@Serializable
class Chapter(
    val id: Int,
    @SerialName("posi") val number: Double,
    val title: String,
    val date: String,
)

@Serializable
class ReaderData(
    @SerialName("news_id") private val comicId: Int,
    @SerialName("chapter_id") private val chapterId: Int,
    @SerialName("rk") private val token: String,
    @SerialName("rp") private val mode: String,
    @SerialName("rv") private val difficulty: Int,
    val images: List<String>,
) {
    fun solve(): PagesRequest {
        val nonce = Random.nextBytes(8).toHexString()
        val solution = generateSequence(0) { it + 1 }.first {
            "$token|$nonce|$mode|$it".sha256().readIntBigEndian(0).countLeadingZeroBits() >= difficulty
        }
        return PagesRequest(comicId, chapterId, token, nonce, solution.toString(), mode, hydrate = 1)
    }
}

@Serializable
class PagesRequest(
    @SerialName("news_id") private val comicId: Int,
    @SerialName("chapter_id") private val chapterId: Int,
    @SerialName("rk") private val token: String,
    @SerialName("rn") private val nonce: String,
    @SerialName("rs") private val solution: String,
    @SerialName("rp") private val mode: String,
    private val hydrate: Int,
)

@Serializable
class PagesResponse(
    val data: PagesData,
)

@Serializable
class PagesData(
    val images: List<String>,
    val pages: Int,
)

@Serializable
class RelatedComic(
    val name: String,
    val url: String,
    val thumbnail: String?,
)
