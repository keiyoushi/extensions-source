package eu.kanade.tachiyomi.multisrc.zeistmanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup

private val CROPPED_SEGMENT_REGEX = Regex("""/s.+?-c/""")
private val CROPPED_SUFFIX_REGEX = Regex("""=s(?!.*=s).+?-c$""")

@Serializable
class ZeistMangaDto(
    val feed: ZeistMangaFeedDto?,
)

@Serializable
class ZeistMangaFeedDto(
    @SerialName("openSearch\$totalResults") val totalResults: TotalResult?,
    val category: List<ZeistMangaCategoryDto>? = emptyList(),
    val entry: List<ZeistMangaEntryDto>? = emptyList(),
)

@Serializable
class ZeistMangaEntryDto(
    val title: ZeistMangaEntryTitleDto?,
    val published: ZeistMangaEntryPublishedDto?,
    val updated: ZeistMangaEntryUpdatedDto?,
    val category: List<ZeistMangaEntryCategory>? = emptyList(),
    @SerialName("link") val url: List<ZeistMangaEntryLink>? = emptyList(),
    val content: ZeistMangaEntryContentDto?,
    @SerialName("media\$thumbnail") val thumbnail: ZeistMangaEntryThumbnail?,
) {
    fun toSManga(baseurl: String): SManga = SManga(
        url = getChapterLink(url!!).substringAfter(baseurl),
        title = title!!.t,
        thumbnailUrl = if (thumbnail == null) getThumbnailFromContent(content!!) else getThumbnail(thumbnail),
    )

    fun toSChapter(baseurl: String, dateUpload: Long = 0L): SChapter = SChapter(
        url = getChapterLink(url!!).substringAfter(baseurl),
        name = title!!.t,
        dateUpload = dateUpload,
    )

    fun getPublishedDate() = published?.t?.trim()

    fun getUpdatedDate() = updated?.t?.trim()

    private fun getChapterLink(list: List<ZeistMangaEntryLink>): String = list.first { it.rel == "alternate" }.href

    private fun getThumbnail(thumbnail: ZeistMangaEntryThumbnail): String = thumbnail.url.replace(CROPPED_SEGMENT_REGEX, "/w600/")
        .replace(CROPPED_SUFFIX_REGEX, "=w600")

    private fun getThumbnailFromContent(html: ZeistMangaEntryContentDto): String {
        val document = Jsoup.parseBodyFragment(html.t)
        return document.selectFirst("img")!!.attr("src")
    }
}

@Serializable
class ZeistMangaCategoryDto(
    val term: String,
)

@Serializable
class ZeistMangaEntryTitleDto(
    @SerialName("\$t") val t: String,
)

@Serializable
class ZeistMangaEntryPublishedDto(
    @SerialName("\$t") val t: String,
)

@Serializable
class ZeistMangaEntryUpdatedDto(
    @SerialName("\$t") val t: String,
)

@Serializable
class ZeistMangaEntryContentDto(
    @SerialName("\$t") val t: String,
)

@Serializable
class TotalResult(
    @SerialName("\$t") val t: String,

)

@Serializable
class ZeistMangaEntryLink(
    val rel: String,
    val href: String,
)

@Serializable
class ZeistMangaEntryCategory(
    val term: String,
)

@Serializable
class ZeistMangaEntryThumbnail(
    val url: String,
)

@Serializable
class FeedUrl(
    val url: String,
    val old: Boolean,
    val new: Boolean,
    val category: String,
)
