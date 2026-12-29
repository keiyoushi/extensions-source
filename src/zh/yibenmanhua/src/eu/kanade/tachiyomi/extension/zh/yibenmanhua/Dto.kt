package eu.kanade.tachiyomi.extension.zh.yibenmanhua

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ApiResponse<T>(val data: T)

@Serializable
class MangaList(
    private val list: List<Manga>,
    @SerialName("max_page") private val maxPage: Int,
) {
    fun toMangasPage(page: Int) = MangasPage(list.map { it.toSManga() }, page < maxPage)
}

@Serializable
class Manga(
    private val id: String,
    private val title: String,
    private val author: String,
    private val information: String,
    @SerialName("pc_v_cover") private val cover: String,
    @SerialName("is_end") private val status: String?,
    @SerialName("cartoon_tags") private val tags: List<String> = emptyList(),
) {
    fun toSManga() = SManga(
        url = id,
        title = title,
        thumbnailUrl = cover,
        author = author.removeEditor(),
        description = MarkdownDescription.Builder().description(information).build(),
        genres = tags,
        status = when (status) {
            "1" -> SManga.Status.ONGOING
            "2" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
    )
}

@Serializable
class ImageList(
    private val type: String,
    private val list: List<Image>,
    @SerialName("japan_list") private val rightToLeftList: List<Image>,
) {
    fun toPages(): List<Page> {
        // `list` has the left half of a double page first, whatever the reading direction
        val images = if (type == RIGHT_TO_LEFT) rightToLeftList else list
        // The query asks for a resized copy
        return images.mapIndexed { index, image -> Page(index, imageUrl = image.img.substringBefore('?')) }
    }

    @Serializable
    class Image(val img: String)
}

fun String.removeEditor() = replace(EDITOR_REGEX, "")

private const val RIGHT_TO_LEFT = "3"
private val EDITOR_REGEX = Regex("""\s*(?:责编|编辑)：.*""")
