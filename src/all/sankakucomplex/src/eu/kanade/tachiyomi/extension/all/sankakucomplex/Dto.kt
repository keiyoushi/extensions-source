package eu.kanade.tachiyomi.extension.all.sankakucomplex

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.escapeMarkdown
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Serializable
class BookListDto(
    val pools: PageDto<PoolDto>,
    val series: PageDto<SeriesDto>,
)

@Serializable
class PageDto<T>(
    val data: List<T>,
)

@Serializable
class SeriesDto(
    private val id: String,
    private val name: String,
    @SerialName("sample_url") private val sampleUrl: String? = null,
    private val firstPool: PoolDto? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = "/series/$id"
        title = name
        thumbnailUrl = sampleUrl ?: firstPool?.sampleUrl
    }
}

@Serializable
class SeriesDataDto(
    val seriesV2: SeriesDetailsDto,
)

@Serializable
class SeriesDetailsDto(
    private val name: String,
    private val nameJa: String? = null,
    private val descriptionEn: String? = null,
    private val description: String? = null,
    private val isCompleted: Boolean,
    val poolCount: Int,
    private val coverPool: CoverPoolDto? = null,
    private val tags: List<SeriesTagDto>,
    private val pools: List<SeriesPoolDto>,
) {
    val books: List<SeriesPoolDto>
        get() = pools.filter { it.status != "deleted" && !it.isBlacklisted }

    fun toDetails(manga: SManga, loggedIn: Boolean): SManga {
        val visible = books
        val tags = (tags + visible.flatMap { it.tags }).map { it.type to it.displayName }
        val text = descriptionEn ?: description
        val count = if (visible.size < poolCount && !loggedIn) "${visible.size} of $poolCount books, log in via WebView for all" else "${visible.size} books"

        return manga.apply {
            title = name
            thumbnailUrl = thumbnailUrl ?: coverPool?.coverPost?.previewUrl
            author = tags.namesOf(TAG_ARTIST)
            artist = author
            genres = tags.genres()
            status = if (isCompleted) SManga.Status.COMPLETED else SManga.Status.ONGOING
            description = MarkdownDescription.Builder()
                .info(count, tags.namesOf(TAG_LANGUAGE))
                .markdown(text?.dtextToMarkdown())
                .build()
            altTitles = listOfNotNull(nameJa).filter { it != name }
        }
    }

    fun toSChapterList() = books.sortedByDescending { it.sequence }.map { it.toSChapter() }
}

@Serializable
class CoverPoolDto(
    val coverPost: CoverPostDto? = null,
)

@Serializable
class CoverPostDto(
    val previewUrl: String? = null,
)

@Serializable
class SeriesPoolDto(
    private val id: String,
    private val nameEn: String? = null,
    private val name: String? = null,
    val status: String,
    val isBlacklisted: Boolean,
    private val createdAt: String,
    @SerialName("sequenceV2") val sequence: Int,
    val tags: List<SeriesTagDto>,
) {
    fun toSChapter() = SChapter.create().apply {
        url = "/books/$id"
        name = (nameEn ?: this@SeriesPoolDto.name)?.replace('_', ' ') ?: "Book $sequence"
        chapterNumber = sequence.toFloat()
        dateUpload = createdAt.toLong() * 1000
    }
}

@Serializable
class SeriesTagDto(
    @SerialName("tagType") val type: Int,
    private val nameEn: String? = null,
    private val name: String,
) {
    val displayName: String
        get() = nameEn ?: name.replace('_', ' ')
}

@Serializable
class PoolDto(
    private val id: String,
    private val name: String?,
    @SerialName("name_ja") private val nameJa: String? = null,
    @SerialName("description_en") private val descriptionEn: String? = null,
    private val description: String? = null,
    @SerialName("created_at") private val createdAt: String,
    @SerialName("post_count") val postCount: Int,
    @SerialName("fav_count") private val favCount: Int? = null,
    private val rating: String? = null,
    @SerialName("sample_url") val sampleUrl: String? = null,
    private val tags: List<TagDto> = emptyList(),
    @SerialName("post_tags") private val postTags: List<TagDto> = emptyList(),
    @SerialName("redirect_to_signup") val redirectToSignup: Boolean = false,
    val posts: List<PostDto> = emptyList(),
) {
    fun toSManga() = name?.let {
        SManga.create().apply {
            url = "/books/$id"
            title = it
            thumbnailUrl = sampleUrl
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
        }
    }

    fun toDetails(manga: SManga): SManga {
        val tags = (tags + postTags).map { it.type to it.displayName }
        val text = descriptionEn ?: description

        return manga.apply {
            title = name!!
            thumbnailUrl = sampleUrl ?: thumbnailUrl
            author = tags.namesOf(TAG_ARTIST)
            artist = author
            genres = tags.genres()
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
            description = MarkdownDescription.Builder()
                .info(
                    if (posts.size < postCount) "${posts.size} of $postCount pages" else "$postCount pages",
                    CONTENT_RATINGS[this@PoolDto.rating],
                    tags.namesOf(TAG_LANGUAGE),
                )
                .markdown(text?.dtextToMarkdown())
                .build()
            contentRating = when (this@PoolDto.rating) {
                "s" -> SManga.ContentRating.Everyone
                "q" -> SManga.ContentRating.Mature
                "e" -> SManga.ContentRating.Adults
                else -> null
            }
            stats = SManga.Stats(likes = favCount?.takeIf { it > 0 }?.toLong())
            extraInfo = listOf(
                SManga.ExtraInfo("Circle", tags.namesOf(TAG_STUDIO)),
                SManga.ExtraInfo("Characters", tags.namesOf(TAG_CHARACTER)),
            )
            altTitles = listOfNotNull(nameJa).filter { it != name }
        }
    }

    fun toSChapter() = SChapter.create().apply {
        url = "/books/$id"
        name = "Book"
        dateUpload = DATE_FORMAT.tryParseDateTime(createdAt, API_ZONE)
    }
}

@Serializable
class TagDto(
    val type: Int,
    @SerialName("name_en") private val nameEn: String? = null,
    private val tagName: String,
) {
    val displayName: String
        get() = nameEn ?: tagName.replace('_', ' ')
}

@Serializable
class PostDto(
    val sequence: Int? = null,
    @SerialName("file_url") val fileUrl: String? = null,
    @SerialName("redirect_to_signup") val redirectToSignup: Boolean = false,
)

@Serializable
class SeriesVariablesDto(
    val seriesId: String,
)

@Serializable
class RefreshDto(
    @SerialName("refresh_token") val refreshToken: String,
)

@Serializable
class TokenDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("access_token_ttl") val accessTokenTtl: Long,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("refresh_token_ttl") val refreshTokenTtl: Long,
)

@Serializable
class JwtDto(
    val exp: Long,
)

private const val TAG_ARTIST = 1
private const val TAG_STUDIO = 2
private const val TAG_COPYRIGHT = 3
private const val TAG_CHARACTER = 4
private const val TAG_GENRE = 5
private const val TAG_MEDIUM = 8
private const val TAG_LANGUAGE = 21

private val CONTENT_RATINGS = mapOf("s" to "G", "q" to "R15+", "e" to "R18+")

private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

// The REST API's created_at is 10 hours behind the GraphQL epoch for the same pool, all year round
private val API_ZONE = ZoneOffset.ofHours(-10)

private val DTEXT_LINK = Regex(""""([^"]+)":(https?://\S+)""")
private val DTEXT_WIKI = Regex("""\[\[([^\]]+)]]""")

private fun List<Pair<Int, String>>.namesOf(type: Int) = filter { it.first == type }.map { it.second }.distinct().joinToString().ifEmpty { null }

// Format, genre and parody tags
private fun List<Pair<Int, String>>.genres() = listOf(TAG_MEDIUM, TAG_GENRE, TAG_COPYRIGHT)
    .flatMap { type -> filter { it.first == type }.map { it.second } }
    .distinct()

// Sankaku's DText: "text":url links and [[tag]] wiki links
private fun String.dtextToMarkdown(): String {
    val withoutWiki = DTEXT_WIKI.replace(this) { it.groupValues[1] }
    var last = 0
    return buildString {
        DTEXT_LINK.findAll(withoutWiki).forEach { match ->
            append(withoutWiki.substring(last, match.range.first).escapeMarkdown())
            append("[${match.groupValues[1].escapeMarkdown()}](${match.groupValues[2]})")
            last = match.range.last + 1
        }
        append(withoutWiki.substring(last).escapeMarkdown())
    }
}
