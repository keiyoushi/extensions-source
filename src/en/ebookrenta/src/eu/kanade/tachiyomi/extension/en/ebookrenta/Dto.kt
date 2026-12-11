package eu.kanade.tachiyomi.extension.en.ebookrenta

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup

@Serializable
class SearchResponse(
    val total: Int,
    val items: List<SeriesItem>,
)

@Serializable
class SeriesItem(
    @SerialName("series_id") private val seriesId: String,
    @SerialName("series_name") private val seriesName: String,
    private val author: List<String>,
    @SerialName("genre_main") private val genreMain: List<String>,
    @SerialName("is_completed") private val isCompleted: Boolean,
    @SerialName("series_desc") private val seriesDesc: String?,
    @SerialName("last_prd_ser") private val lastPrdSer: String?,
) {
    fun toSManga(imageHost: String) = SManga.create().apply {
        url = seriesId
        title = seriesName
        author = this@SeriesItem.author.takeIf { it.isNotEmpty() }?.joinToString()
        genre = genreMain.takeIf { it.isNotEmpty() }?.joinToString { it.replace('_', ' ') }
        status = if (isCompleted) SManga.Status.COMPLETED else SManga.Status.ONGOING
        description = MarkdownDescription.Builder()
            .description(seriesDesc?.let { Jsoup.parseBodyFragment(it).body() })
            .build()
        thumbnailUrl = lastPrdSer?.let { "$imageHost/lc/sc/item/cover/9-$it-c400.jpg" }
    }
}
