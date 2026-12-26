package eu.kanade.tachiyomi.multisrc.comiciviewer

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.escapeMarkdown
import keiyoushi.utils.get
import keiyoushi.utils.parseAs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.buildJsonObject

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
    fun toSManga() = SManga(url = hash, title = img.alt, thumbnailUrl = img.thumbnail)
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
        put("hash", element[2]!!)
        put("img", element.findImg()!!)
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
    private val isSexualExpression: Boolean?,
    private val isExtremeExpression: Boolean?,
    private val numFavorite: Long?,
    private val numLikesTotal: Long?,
) {
    fun toSManga(): SManga {
        val authors = author.orEmpty()
        val nodes = description?.takeIf { it.isNotBlank() }?.parseAs<List<DescriptionNode>>().orEmpty()
        return SManga(
            url = id,
            title = name,
            thumbnailUrl = images?.firstOrNull()?.url,
            author = authors.joinToString { it.name }.ifEmpty { null },
            artist = authors.filter { it.isArtist }.ifEmpty { authors }.joinToString { it.name }.ifEmpty { null },
            // isCompleted leaves out one-shots, and is always false on some sites
            status = if (isCompleted == true || status in FINISHED_STATUSES) SManga.Status.COMPLETED else SManga.Status.ONGOING,
            contentRating = if (isSexualExpression == true || isExtremeExpression == true) SManga.ContentRating.Mature else null,
            description = MarkdownDescription.Builder()
                .markdown(nodes.joinToString("\n") { node -> node.children.joinToString("") { it.toMarkdown() } })
                .build(),
            genres = tag?.map { it.name }.orEmpty(),
            stats = SManga.Stats(likes = numLikesTotal, followers = numFavorite),
        )
    }

    companion object {
        private val FINISHED_STATUSES = setOf("完結", "読み切り")
    }
}

@Serializable
class Author(
    val name: String,
    private val role: String?,
) {
    val isArtist get() = role in ARTIST_ROLES

    companion object {
        private val ARTIST_ROLES = setOf("漫画", "まんが", "作画", "画", "著", "著者", "Comic", "Manga", "Art & Story")
    }
}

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
    private val text: String?,
    private val url: String?,
    private val children: List<DescriptionChild>?,
) {
    fun toMarkdown(): String {
        if (text != null) return text.escapeMarkdown()
        val inner = children.orEmpty().joinToString("") { it.toMarkdown() }
        return if (url != null) "[$inner]($url)" else inner
    }
}

@Serializable
class Episode(
    val id: String,
    private val title: String,
    private val datePublished: Long?,
    private val numLikes: Long?,
    private val thumbnailImages: List<EpisodeImage>?,
) {
    fun toSChapter(access: EpisodeAccess?) = SChapter(
        url = id,
        name = title,
        number = partNumber(),
        dateUpload = datePublished?.let { it * 1000L } ?: 0L,
        thumbnail = thumbnail(),
        contentAccess = if (access?.isLocked == true) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        note = if (access?.needsLogin == true) "Login required" else null,
        stats = SChapter.Stats(likes = numLikes),
    )

    private fun thumbnail(): SChapter.Thumbnail? {
        val image = thumbnailImages?.firstOrNull { it.size == "medium" } ?: return null
        // Only the original has its dimensions, and not on every site
        return SChapter.Thumbnail(image.url, thumbnailImages.firstNotNullOfOrNull { it.aspectRatio } ?: (1200.0 / 630))
    }

    // The app reads 127 off both "127-①" and "127-②", 2 off "第2話①" and "第2話②"
    private fun partNumber(): Double {
        val (chapter, part) = PART_REGEX.find(title)?.destructured ?: return Double.NaN
        return "$chapter.${part.single() - '①' + 1}".toDouble()
    }

    companion object {
        private val PART_REGEX = Regex("""([0-9]+)話?-?([①-⑨])$""")
    }
}

@Serializable
class EpisodeImage(
    val size: String,
    val url: String,
    private val width: Int?,
    private val height: Int?,
) {
    val aspectRatio get() = if (width != null && height != null) width.toDouble() / height else null
}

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
