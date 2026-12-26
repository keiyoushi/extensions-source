package eu.kanade.tachiyomi.extension.en.emaqi

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

// Variables
@Suppress("unused")
@Serializable
class SeriesVariables(
    private val slug: String,
    private val mangaAfter: String?,
)

@Suppress("unused")
@Serializable
class SearchVariables(
    private val input: SearchInput,
)

@Suppress("unused")
@Serializable
class SearchInput(
    private val keyword: String,
    private val tagSlugGroups: List<TagGroup>,
    private val page: Int,
    private val limit: Int,
)

@Suppress("unused")
@Serializable
class TagGroup(
    private val tagSlugs: List<String>,
)

@Suppress("unused")
@Serializable
class DetailsVariables(
    private val comicId: String,
)

@Suppress("unused")
@Serializable
class ChapterViewerVariables(
    private val comicId: String,
    private val chapterNumber: Int,
)

@Suppress("unused")
@Serializable
class VolumeViewerVariables(
    private val comicId: String,
    private val volumeNumber: Int,
)

// Responses
@Serializable
class SeriesResponse(
    val homeSection: HomeSection,
)

@Serializable
class HomeSection(
    val mangaConn: MangaConn,
)

@Serializable
class MangaConn(
    val edges: List<Edge>,
    val pageInfo: PageInfo,
)

@Serializable
class Edge(
    val node: Node,
)

@Serializable
class PageInfo(
    val hasNextPage: Boolean,
    val endCursor: String,
)

@Serializable
class Node(
    val comic: Comic,
)

@Serializable
class Comic(
    private val comicId: String,
    private val slug: String,
    private val title: String,
    private val cover: Cover?,
) {
    fun toSManga() = SManga.create().apply {
        url = comicId
        title = this@Comic.title
        thumbnailUrl = cover?.url
        memo = buildJsonObject {
            put("slug", slug)
        }
    }
}

@Serializable
class Cover(
    val url: String?,
)

@Serializable
class SearchResponse(
    val searchComics: SearchResult,
)

@Serializable
class SearchResult(
    val comics: List<Comic>,
    val hasNextPage: Boolean,
)

@Serializable
class ComicDataResponse(
    val comicVolumes: ComicVolumes,
    val chapters: List<Chapter>,
)

@Serializable
class ComicVolumes(
    val comic: ComicDetails,
    val volumes: List<Volume>,
)

@Serializable
class ComicDetails(
    val slug: String,
    private val title: String,
    private val synopsis: String?,
    private val rating: Int?,
    private val creators: List<String>?,
    private val publisher: String?,
    private val completed: Boolean?,
    private val cover: Cover?,
    private val genres: List<Genre>?,
) {
    fun toSManga() = SManga.create().apply {
        title = this@ComicDetails.title
        author = creators?.joinToString()
        description = synopsis
        extraInfo = listOf(
            SManga.ExtraInfo("Publisher", publisher),
            SManga.ExtraInfo("Age limit", this@ComicDetails.rating?.let { "$it+" }),
        )
        genres = this@ComicDetails.genres?.map { it.name }.orEmpty()
        status = if (completed == true) SManga.Status.COMPLETED else SManga.Status.ONGOING
        thumbnailUrl = cover?.url
        memo = buildJsonObject {
            put("slug", slug)
        }
    }
}

@Serializable
class Genre(
    val name: String,
)

@Serializable
class Chapter(
    private val comicId: String,
    private val chapterNumber: Int,
    private val name: String,
    private val purchased: Boolean?,
    private val free: Boolean?,
    private val releasesAt: String?,
) {
    val isLocked: Boolean
        get() = purchased == false && free == false

    fun toSChapter(comicSlug: String) = SChapter.create().apply {
        url = this@Chapter.chapterNumber.toString()
        name = this@Chapter.name
        dateUpload = Instant.tryParse(releasesAt)
        number = this@Chapter.chapterNumber.toDouble()
        contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open
        memo = buildJsonObject {
            put("type", "chapter")
            put("comicId", comicId)
            put("slug", comicSlug)
        }
    }
}

@Serializable
class Volume(
    private val comicId: String,
    private val volumeNumber: Int,
    private val eisbn: String?,
    private val slug: String,
    private val name: String,
    private val trialPage: Int?,
    private val purchased: Boolean?,
    private val free: Boolean?,
    private val releasesAt: String?,
) {
    val isLocked: Boolean
        get() = purchased == false && free == false

    private val isPreview: Boolean
        get() = isLocked && trialPage != null && trialPage > 0

    fun toSChapter(comicSlug: String) = SChapter.create().apply {
        val preview = if (isPreview) "(Preview) " else ""
        url = eisbn ?: volumeNumber.toString()
        name = preview + this@Volume.name.ifEmpty { "Oneshot" }
        dateUpload = Instant.tryParse(releasesAt)
        volume = volumeNumber
        number = volumeNumber.toDouble()
        contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open
        memo = buildJsonObject {
            put("type", "volume")
            put("comicId", comicId)
            put("slug", if (slug.isEmpty()) comicSlug else "$comicSlug-$slug")
            put("volumeNumber", volumeNumber)
        }
    }
}

@Serializable
class ViewerResponse(
    @JsonNames("manga") val chapter: Viewer,
)

@Serializable
class Viewer(
    val contents: Contents?,
)

@Serializable
class Contents(
    val pages: List<ContentPage>,
    val hash: String,
)

@Serializable
class ContentPage(
    val url: String,
)

@Suppress("unused")
@Serializable
class LoginRequestBody(
    private val email: String,
    private val password: String,
    private val returnSecureToken: Boolean,
)

@Suppress("unused")
@Serializable
class RefreshRequestBody(
    @SerialName("grant_type") private val grantType: String,
    @SerialName("refresh_token") private val refreshToken: String,
)

@Serializable
class LoginResponse(
    @JsonNames("id_token") val idToken: String,
    @JsonNames("refresh_token") val refreshToken: String,
)
