package eu.kanade.tachiyomi.extension.uk.honeymanga

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.escapeMarkdown
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

// ============================== Catalog Search ===============================
@Serializable
class CatalogResponseDto(
    val data: List<ResponseData>,
    private val cursorNext: JsonObject?, // Next page doesn't exist if it's null. Content doesn't matter
) {
    val hasNextPage: Boolean get() = cursorNext?.isEmpty() == false
}

@Serializable
class ResponseData(
    private val id: String,
    private val posterId: String,
    private val title: String,
    private val type: String,
    private val genres: List<String>? = emptyList(),
    private val adult: String,
) {
    fun toSManga(imageUrl: String, blockedTypes: Set<String>? = emptySet(), blockedGenres: Set<String>? = emptySet(), contentShown: String? = null): SManga? {
        if (blockedTypes?.contains(type) == true) return null
        if (blockedGenres?.intersect(genres?.toSet().orEmpty())?.isNotEmpty() == true) return null
        if (contentShown == "IN" && adult != "18+") return null
        if (contentShown == "NOT_IN" && adult == "18+") return null

        // Temporary solution: one of the translation teams left site and renamed all their manga, deleting all images in chapters
        // Link to that team page: https://honey-manga.com.ua/team/e0fc2dda-2547-4822-8c5a-3c6eb34f1da3
        // Hiding all their content by part of the message in title
        if (title.contains("Наша команда покидає Honey Manga")) return null

        return SManga(
            title = title,
            thumbnailUrl = "$imageUrl/$posterId",
            url = id, // old format: "$baseUrl/book/$id"
        )
    }
}

// ============================== Manga ===============================
@Serializable
class CompleteMangaDto(
    private val id: String,
    private val posterId: String,
    private val title: String,
    private val description: String?,
    private val type: String,
    private val authors: List<String>?,
    private val artists: List<String>?,
    private val genresAndTags: List<String>?,
    private val titleStatus: String?,
    private val adult: String?,
    private val rate: Float?,
    private val votenums: Int?,
    private val likes: String?,
    private val views: String?,
    private val bookmarked: String?,
    private val alternativeTitle: String?,
    private val translationStatus: String?,
) {
    fun toSManga(imageUrl: String): SManga = SManga(
        title = title,
        thumbnailUrl = "$imageUrl/$posterId",
        url = id, // old format: "$baseUrl/book/$id"
        description = description?.escapeMarkdown(),
        genres = buildList {
            adult?.takeIf { it == "18+" }?.let { add(it) }
            add(type)
            addAll(genresAndTags.orEmpty())
        },
        artist = artists?.joinToString(),
        author = authors?.joinToString(),
        status = when (titleStatus.orEmpty()) {
            "Онґоїнґ" -> SManga.Status.ONGOING
            "Завершено" -> SManga.Status.COMPLETED
            "Покинуто" -> SManga.Status.DROPPED
            "Призупинено" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        rating = SManga.Rating.of(rate, max = 10, votes = votenums),
        stats = SManga.Stats(
            views = views?.toLongOrNull(),
            likes = likes?.toLongOrNull(),
            followers = bookmarked?.toLongOrNull(),
        ),
        altTitles = alternativeTitle?.split("/")?.map { it.trim() }?.filterNot(String::isBlank).orEmpty(),
        extraInfo = listOfNotNull(
            SManga.ExtraInfo("Статус перекладу", translationStatus),
        ),
    )
}

// ============================== Chapter ===============================
@Serializable
class ChapterResponse(
    val data: List<ChapterResponseList>,
    val total: Int,
)

@Serializable
class ChapterResponseList(
    private val id: String,
    private val volume: Int,
    private val chapterNum: Int,
    private val subChapterNum: Int,
    private val title: String,
    private val mangaId: String,
    private val lastUpdated: String,
    private val isMonetized: Boolean,
    private val likes: Int?,
    private val views: Int?,
) {
    private val invalidTitles = setOf("", "-", "--", "title", "Title")
    fun toSChapter(hideLocked: Boolean): SChapter? {
        if (hideLocked && isMonetized) return null
        val suffix = if (subChapterNum == 0) "" else ".$subChapterNum"
        val titleCheck = if (title in invalidTitles || title.contains("Розділ", ignoreCase = true)) "" else " $title"
        return SChapter(
            url = id, // old format: "$baseUrl/read/$id/$mangaId"
            name = "Том ${this@ChapterResponseList.volume} - Розділ $chapterNum$suffix$titleCheck",
            volume = this@ChapterResponseList.volume,
            number = if (subChapterNum == 0) {
                chapterNum.toDouble()
            } else {
                chapterNum.toDouble() + (subChapterNum.toDouble() / 10)
            },
            contentAccess = if (isMonetized) {
                SChapter.ContentAccess.Locked
            } else {
                SChapter.ContentAccess.Open
            },
            dateUpload = Instant.parseOrNull(lastUpdated)?.toEpochMilliseconds() ?: 0L,
            memo = buildJsonObject {
                put("locked", isMonetized)
                put("mangaId", mangaId)
            },
            stats = SChapter.Stats(views = views?.toLong(), likes = likes?.toLong()),
        )
    }
}

// ============================== Pages ===============================
@Serializable
class ChapterPages(
    private val frameIndex: Int,
    private val dataUrl: String,
) {
    fun toPage(imgUrl: String): Page = Page(index = frameIndex, imageUrl = "$imgUrl${dataUrl.removePrefix("public-resources")}")
}

// ============================== Search Request ===============================
@Serializable
class SearchRequestBody(
    val page: Int,
    val pageSize: Int,
    val sort: SearchSort,
    val filters: List<SearchFilter>?,
)

@Serializable
class SearchSort(
    var sortBy: String,
    var sortOrder: String,
)

@Serializable
class SearchFilter(
    val filterBy: String,
    val filterOperator: String,
    val filterValue: List<String>,
)
