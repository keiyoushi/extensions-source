package eu.kanade.tachiyomi.extension.en.fanon

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
class ConvexRequest<T>(
    private val path: String,
    private val args: T,
    private val format: String,
)

@Serializable
class ConvexResponse<T>(
    val status: String,
    val value: T?,
)

@Serializable
class ListArgs(
    private val numItems: Int,
    private val sortBy: String,
    private val fanficFilter: String? = null,
    private val fandomIds: List<String>? = null,
    private val startIndexKey: JsonElement? = null,
)

@Serializable
object EmptyArgs

@Serializable
class SearchArgs(private val searchText: String)

@Serializable
class FanficListDto(
    val fanfics: List<FanficCardDto>,
    val hasMore: Boolean,
    val nextStartIndexKey: JsonElement?,
)

@Serializable
class FanficCardDto(
    private val fanficSlug: String,
    private val name: String,
    val medium: String,
    private val updatedAt: Double?,
    private val description: String?,
    private val whatIf: String?,
    private val containsAi: Boolean = false,
    private val creatorCredits: List<CreatorDto> = emptyList(),
    private val fandoms: List<NameDto> = emptyList(),
) {
    fun toSManga() = SManga.create().apply {
        setFanfic(fanficSlug, name, updatedAt, creatorCredits, fandoms, containsAi)
        description = MarkdownDescription.Builder()
            .description(this@FanficCardDto.description)
            .build()
        extraInfo = listOf(SManga.ExtraInfo("What if", whatIf))
    }
}

@Serializable
class SearchResultsDto(val fanfics: List<SearchResultDto>)

@Serializable
class SearchResultDto(
    private val fanficSlug: String,
    private val name: String,
    val medium: String,
    private val version: Double?,
) {
    fun toSManga() = SManga.create().apply {
        url = "/fanfics/$fanficSlug"
        title = name
        thumbnailUrl = thumbnailUrl(fanficSlug, version)
    }
}

@Serializable
class FandomDto(
    val fandomId: String,
    val name: String,
)

@Serializable
class FanficPageDto(
    val fanfic: FanficDto,
    val episodes: List<EpisodeDto>,
    private val followers: Int?,
) {
    // Video series have no pages to read
    val comicEpisodes get() = if (fanfic.medium == "FANCOMIC") episodes else emptyList()

    fun toSManga() = fanfic.toSManga(comicEpisodes.size, comicEpisodes.sumOf { it.views ?: 0.0 }.toLong(), followers)
}

@Serializable
class FanficDto(
    val fanficSlug: String,
    private val name: String,
    val medium: String,
    private val description: String?,
    private val whatIf: String?,
    private val adaptedFrom: String?,
    private val status: String?,
    private val updatedAt: Double?,
    private val containsAi: Boolean = false,
    private val creatorCredits: List<CreatorDto> = emptyList(),
    private val fandoms: List<NameDto> = emptyList(),
    private val tags: List<NameDto> = emptyList(),
) {
    fun toSManga(episodes: Int, views: Long, followers: Int?) = SManga.create().apply {
        setFanfic(fanficSlug, name, updatedAt, creatorCredits, fandoms + tags, containsAi)
        description = MarkdownDescription.Builder()
            .info("$episodes episodes")
            .description(this@FanficDto.description)
            .build()
        stats = SManga.Stats(views = views.takeIf { it > 0 }, followers = followers?.toLong())
        externalLinks = listOf(SManga.ExternalLink("Adapted from", adaptedFrom))
        extraInfo = listOf(SManga.ExtraInfo("What if", whatIf))
        status = when (this@FanficDto.status) {
            "ONGOING" -> SManga.Status.ONGOING
            "COMPLETED" -> SManga.Status.COMPLETED
            "ON HIATUS" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }
}

private fun SManga.setFanfic(
    fanficSlug: String,
    name: String,
    version: Double?,
    credits: List<CreatorDto>,
    tags: List<NameDto>,
    containsAi: Boolean,
) {
    url = "/fanfics/$fanficSlug"
    title = name
    thumbnailUrl = thumbnailUrl(fanficSlug, version)
    author = credits.filter { "AUTHOR" in it.roles }.joinToString { it.nickname }.ifEmpty { null }
    artist = credits.filter { "ARTIST" in it.roles }.joinToString { it.nickname }.ifEmpty { null }
    genres = (tags.map { it.name.trim() } + listOfNotNull("AI-generated".takeIf { containsAi }))
        .distinctBy { it.lowercase() }
}

@Serializable
class CreatorDto(
    val nickname: String,
    val roles: List<String> = emptyList(),
)

@Serializable
class NameDto(val name: String)

@Serializable
class EpisodeDto(
    val name: String,
    val number: Int,
    private val title: String?,
    private val lastReleasedAt: Double?,
    val views: Double?,
    val fancomic: FancomicDto?,
) {
    fun toSChapter(fanficSlug: String) = SChapter.create().apply {
        url = "/fanfics/$fanficSlug/episodes/${this@EpisodeDto.name}"
        val label = "Episode ${this@EpisodeDto.number}"
        val title = title?.trim().orEmpty()
        name = when {
            title.startsWith(label, ignoreCase = true) && title.getOrNull(label.length)?.isDigit() != true -> title
            title.isEmpty() -> label
            else -> "$label: $title"
        }
        chapterNumber = this@EpisodeDto.number.toFloat()
        dateUpload = lastReleasedAt?.toLong() ?: 0L
    }
}

@Serializable
class FancomicDto(
    val pageCount: Int,
    val pages: List<PageDto> = emptyList(),
)

@Serializable
class PageDto(val updatedAt: Double?)

@Serializable
class EpisodeAuthRequest(
    private val fanficSlug: String,
    private val episodeNumbers: List<Int>,
)

private fun thumbnailUrl(fanficSlug: String, version: Double?) = "$MEDIA_URL/v_${version?.toLong() ?: 1}/w_1200/f_auto/c_fill/src/Fanfics/$fanficSlug/Thumbnail"

const val MEDIA_URL = "https://media.aws.fanon.co/images/view"
