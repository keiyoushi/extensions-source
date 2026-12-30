package eu.kanade.tachiyomi.extension.all.mangataro

import eu.kanade.tachiyomi.multisrc.mangataro.unescapeHtml
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class GroupChapters(
    val chapters: List<GroupChapter>,
)

@Serializable
class GroupChapter(
    @SerialName("manga_id")
    val mangaId: Int,
    @SerialName("manga_title")
    private val title: String,
    @SerialName("post_date")
    val date: String,
    @SerialName("chapter_type")
    private val type: String,
) {
    val isMedia get() = type == "media"

    fun titleContains(query: String) = title.unescapeHtml().contains(query, ignoreCase = true)
}
