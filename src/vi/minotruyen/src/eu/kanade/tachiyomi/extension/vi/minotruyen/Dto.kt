package eu.kanade.tachiyomi.extension.vi.minotruyen

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.time.Instant

private const val IBYTE_AD_MARKER = "-ad-"
private const val IBYTE_LP_MARKER = "-lp-"
private const val IBYTE_THUMBNAIL_SUFFIX = "~tplv-375lmtcpo0-resize:200:200.webp"

internal fun resolveThumbnailUrl(url: String?, baseUrl: String): String? {
    val normalized = url
        ?.takeIf { it.isNotBlank() }
        ?.let {
            if (it.startsWith("//")) {
                "https:$it"
            } else if (it.startsWith("/")) {
                "$baseUrl$it"
            } else {
                it
            }
        }
        ?: return null

    val parsed = normalized.toHttpUrlOrNull() ?: return normalized
    if (!parsed.host.contains("ibyteimg.com", ignoreCase = true)) return normalized
    if (parsed.encodedPath.contains("~tplv-", ignoreCase = true)) return normalized
    if (!parsed.encodedPath.startsWith("/obj/")) return normalized

    val host = parsed.host.replace(IBYTE_AD_MARKER, IBYTE_LP_MARKER)
    val objectPath = parsed.encodedPath.removePrefix("/obj/")
    return "https://$host/$objectPath$IBYTE_THUMBNAIL_SUFFIX"
}

private fun parseDate(dateStr: String?): Long = dateStr?.let(Instant::parseOrNull)?.toEpochMilliseconds() ?: 0L

@Serializable
class BooksResponse(
    private val meta: ResponseMeta,
    private val data: BooksData,
) {
    fun toSMangaList(baseUrl: String): List<SManga> = data.books.map { it.toSManga(baseUrl) }

    fun hasNextPage(page: Int): Boolean = page < meta.pageCount
}

@Serializable
class ResponseMeta(val pageCount: Int)

@Serializable
class BooksData(val books: List<Book>)

@Serializable
class BookDetailResponse(
    private val data: BookDetailData,
) {
    fun toSManga(baseUrl: String): SManga = data.book.toSManga(baseUrl)
}

@Serializable
class ChaptersResponse(
    private val data: ChaptersData,
) {
    fun toSChapterList(bookId: String): List<SChapter> = data.chapters.map { it.toSChapter(bookId) }
}

@Serializable
class Book(
    private val bookId: Int,
    private val info: BookInfo,
    private val cover: Cover?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = "/books/$bookId",
        title = info.title.trim(),
        thumbnailUrl = resolveThumbnailUrl(cover?.imageUrl, baseUrl),
    )
}

@Serializable
class BookDetailData(val book: BookDetail)

@Serializable
class BookDetail(
    private val bookId: Int,
    private val info: BookInfo,
    private val description: String?,
    private val cover: Cover?,
    private val authors: List<Author> = emptyList(),
    private val tags: List<Tag> = emptyList(),
    private val altInfo: List<AltInfo> = emptyList(),
    @SerialName("_count") private val count: CountDto?,
    private val postedBy: PostedByDto?,
    private val isAdult: Boolean = false,
) {
    fun teamNames(): List<String> = listOfNotNull(
        postedBy?.team?.team?.name ?: postedBy?.name,
    ).map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

    fun toSManga(baseUrl: String): SManga {
        val genreNames = tags.map { it.name }
        val mangaTitle = info.title.trim()
        return SManga(
            url = "/books/$bookId",
            title = mangaTitle,
            altTitles = altInfo.mapNotNull { it.title?.trim() }
                .filter { it.isNotEmpty() && !it.equals(mangaTitle, ignoreCase = true) }
                .distinct(),
            thumbnailUrl = resolveThumbnailUrl(cover?.imageUrl, baseUrl),
            author = authors.mapNotNull { it.author?.name }.joinToString(),
            description = MarkdownDescription.Builder()
                .description(description)
                .build(),
            genres = genreNames,
            originalLanguage = genreNames.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = if (isAdult) SManga.ContentRating.Adults else null,
            stats = SManga.Stats(views = count?.views, followers = count?.followers),
            extraInfo = listOfNotNull(
                count?.chapters?.let { SManga.ExtraInfo("Số chương", it.toString()) },
                teamNames().takeIf { it.isNotEmpty() }?.let { SManga.ExtraInfo("Nhóm dịch", it) },
            ),
        )
    }
}

@Serializable
class AltInfo(
    val title: String?,
    val language: String?,
    val isDefault: Boolean?,
)

@Serializable
class CountDto(
    val views: Long?,
    val followers: Long?,
    val chapters: Int?,
    val comments: Int?,
)

@Serializable
class PostedByDto(
    val name: String?,
    val team: TeamWrapperDto?,
)

@Serializable
class TeamWrapperDto(
    val team: TeamIdDto?,
)

@Serializable
class TeamIdDto(
    val name: String?,
    val teamId: Int?,
)

@Serializable
class Chapter(
    private val title: String?,
    private val chapterId: Int,
    private val chapterNumber: String,
    private val createdAt: String?,
    private val postedBy: PostedByNameDto?,
    @SerialName("_count") private val count: ChapterCountDto?,
) {
    fun toSChapter(bookId: String) = SChapter(
        url = "/books/$bookId/$chapterId",
        name = title?.takeIf { it.isNotBlank() } ?: "Chapter $chapterNumber",
        number = chapterNumber.toDoubleOrNull() ?: Double.NaN,
        scanlators = listOfNotNull(postedBy?.name?.takeIf { it.isNotBlank() }),
        dateUpload = parseDate(createdAt),
        stats = SChapter.Stats(views = count?.views),
    )
}

@Serializable
class PostedByNameDto(
    val name: String?,
)

@Serializable
class ChapterCountDto(
    val views: Long?,
)

@Serializable
class ChaptersData(val chapters: List<Chapter>)

@Serializable
class BookInfo(val title: String)

@Serializable
class Cover(val imageUrl: String)

@Serializable
class Author(val author: AuthorInfo?)

@Serializable
class AuthorInfo(val name: String?)

@Serializable
class Tag(val name: String)

@Serializable
class TagsResponse(
    val data: TagsData,
)

@Serializable
class TagsData(val tags: List<TagOption>)

@Serializable
class TagOption(
    val name: String,
    val tagId: Int,
)

@Serializable
class ChapterServer(
    val content: List<ChapterPage>,
)

@Serializable
class ChapterPage(
    val imageUrl: String,
    @SerialName("drm_data")
    val drmData: String?,
)

@Serializable
class ReaderChapter(
    val chapterId: Int,
    val images: List<ReaderImage>,
)

@Serializable
class ReaderImage(
    val order: Int,
    val servers: List<ReaderPage>,
)

@Serializable
class ReaderPage(
    val imageUrl: String,
    val drmData: String?,
)
