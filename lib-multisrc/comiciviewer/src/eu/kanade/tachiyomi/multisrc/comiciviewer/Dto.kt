package eu.kanade.tachiyomi.multisrc.comiciviewer

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.parseAs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put

@Serializable
class RankingResponse(
    val children: List<
        @Serializable(RankingMangaSerializer::class)
        Ranking,
        >,
)

@Serializable
class Ranking(
    private val hash: String,
    private val img: RankingImg,
) {
    fun toSManga() = SManga.create().apply {
        url = hash
        title = img.alt
        thumbnailUrl = img.thumbnail
    }
}

@Serializable
class RankingImg(
    val alt: String,
    private val src: String?,
    private val srcSet: String?,
) {
    val thumbnail: String?
        get() = srcSet?.substringAfterLast(", ")?.substringBefore(" ") ?: src
}

object RankingMangaSerializer : JsonTransformingSerializer<Ranking>(Ranking.serializer()) {
    override fun transformDeserialize(element: JsonElement) = buildJsonObject {
        val tuple = element.jsonArray
        put("hash", tuple[2])
        put("img", tuple.findImg()!!)
    }
}

internal fun JsonElement.findImg(): JsonObject? = when (this) {
    is JsonObject -> takeIf { "src" in it } ?: values.firstNotNullOfOrNull { it.findImg() }
    is JsonArray -> firstNotNullOfOrNull { it.findImg() }
    else -> null
}

@Serializable
class SearchApiResponse(
    val searchResult: SearchResult,
)

@Serializable
class SearchResult(
    val series: SeriesResult,
)

@Serializable
class SeriesResult(
    val total: Int,
    val series: List<SeriesSummary>,
)

@Serializable
class ApiResponse(
    val series: SeriesData,
)

@Serializable
class SeriesData(
    val summary: SeriesSummary,
    val episodes: List<Episode> = emptyList(),
)

@Serializable
class SeriesSummary(
    private val id: String,
    private val name: String,
    private val description: String?,
    private val author: List<Author>?,
    private val images: List<SeriesImage>?,
    private val tag: List<Tag>?,
    private val status: String?,
    private val isCompleted: Boolean?,
) {
    fun toSManga(): SManga = SManga.create().apply {
        url = id
        title = name
        author = this@SeriesSummary.author?.joinToString { it.name }
        artist = author
        description = this@SeriesSummary.description
            ?.takeIf { it.isNotBlank() }
            ?.parseAs<List<DescriptionNode>>()
            ?.joinToString("\n") { node -> node.children.joinToString("") { it.resolveText().orEmpty() } }
        genres = tag?.map { it.name }.orEmpty()
        thumbnailUrl = images?.firstOrNull()?.url
        // isCompleted leaves out one-shots, and is always false on some sites
        status = if (isCompleted == true || this@SeriesSummary.status in FINISHED_STATUSES) SManga.Status.COMPLETED else SManga.Status.ONGOING
    }
}

private val FINISHED_STATUSES = setOf("完結", "読み切り")

@Serializable
class Author(
    val name: String,
)

@Serializable
class SeriesImage(
    val url: String,
)

@Serializable
class Tag(
    val name: String,
)

@Serializable
class DescriptionNode(
    val children: List<DescriptionChild>,
)

@Serializable
class DescriptionChild(
    val text: String?,
    val url: String?,
    val children: List<DescriptionChild>?,
) {
    fun resolveText(): String? = when {
        text != null -> text
        children != null -> {
            val inner = children.joinToString("") { it.resolveText().orEmpty() }
            if (url != null) "[$inner]($url)" else inner
        }
        else -> null
    }
}

@Serializable
class Episode(
    val id: String,
    private val title: String,
    private val datePublished: Long?,
) {
    fun toSChapter(access: EpisodeAccess?) = SChapter(
        url = id,
        name = title,
        number = partNumber(),
        dateUpload = datePublished?.let { it * 1000L } ?: 0L,
        contentAccess = if (access?.isLocked == true) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        note = if (access?.needsLogin == true) "Login required" else null,
    )

    // The app reads 127 off both "127-①" and "127-②", 2 off "第2話①" and "第2話②"
    private fun partNumber(): Double {
        val (chapter, part) = PART_REGEX.find(title)?.destructured ?: return Double.NaN
        return "$chapter.${part.single() - '①' + 1}".toDouble()
    }
}

private val PART_REGEX = Regex("""([0-9]+)話?-?([①-⑨])$""")

@Serializable
class AccessApiResponse(
    val seriesAccess: SeriesAccess,
)

@Serializable
class SeriesAccess(
    val episodeAccesses: List<EpisodeAccess>,
)

@Serializable
class EpisodeAccess(
    val episodeId: String,
    private val hasAccess: Boolean,
    private val accessType: String,
) {
    val isLocked: Boolean
        get() = !hasAccess

    val needsLogin: Boolean
        get() = isLocked && accessType == "memberOnlyFree"
}

@Serializable
class EpisodeDetailsApiResponse(
    val episode: EpisodeDetails,
)

@Serializable
class EpisodeDetails(
    val series: EpisodeSeries,
    val content: List<EpisodeContent>?,
    val contentId: Int,
    val access: EpisodeAccess?,
) {
    val viewerId: String?
        get() = content?.firstOrNull { it.type == "viewer" }?.viewerId
}

@Serializable
class EpisodeSeries(
    val id: String,
)

@Serializable
class EpisodeContent(
    val type: String,
    val viewerId: String?,
    val url: String?,
)

@Serializable
class ViewerResponse(
    val result: List<PageDto>,
    val totalPages: Int,
)

@Serializable
class PageDto(
    val imageUrl: String,
    val scramble: String,
    val sort: Int,
)

@Serializable
class UserInfoApiResponse(
    val user: UserData?,
)

@Serializable
class UserData(
    val id: String,
)
