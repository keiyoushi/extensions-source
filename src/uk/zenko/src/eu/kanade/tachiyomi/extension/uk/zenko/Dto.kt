package eu.kanade.tachiyomi.extension.uk.zenko

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.escapeMarkdown
import kotlinx.serialization.Serializable

// ============================= Utilities ==============================
private fun getSelectedLanguage(isEng: String, engName: String?, name: String): String = when {
    isEng == "eng" && !engName.isNullOrEmpty() -> engName
    else -> name
}

private fun String.toStatus(): SManga.Status {
    val status = this.lowercase()
    return when (status) {
        "ongoing" -> SManga.Status.ONGOING
        "finished" -> SManga.Status.COMPLETED
        "paused" -> SManga.Status.ON_HIATUS
        "coming_soon" -> SManga.Status.UPCOMING
        else -> SManga.Status.UNKNOWN
    }
}

// ============================= DTO ==============================
@Serializable
class SearchResponse(
    val data: List<SearchDetailsResponse>,
    val meta: Meta,
)

@Serializable
class Meta(
    val hasNextPage: Boolean,
)

@Serializable
class SearchDetailsResponse(
    private val id: Int,
    private val name: String,
    private val engName: String?,
    private val coverImg: String,
    val category: String?,
) {
    fun toSManga(lang: String, imgUrl: String) = SManga(
        url = "/titles/$id",
        title = getSelectedLanguage(lang, engName, name),
        thumbnailUrl = "$imgUrl/$coverImg",
    )
}

@Serializable
class MangaDetailsResponse(
    private val id: Int,
    private val coverImg: String,
    private val bgImg: String,
    private val description: String,
    private val translationStatus: String,
    private val status: String,
    private val name: String,
    private val engName: String?,
    private val originalName: String?,
    private val genres: List<NameList>?,
    private val tags: List<NameList>?,
    private val likesCount: Int?,
    private val viewsCount: Int?,
    private val bookmarksCount: Int?,
    private val writers: List<NameList>?,
    private val painters: List<NameList>?,
    private val ageLimit: Int?,
    private val chaptersCount: Int? = 0,
    private val totalChapterCount: Int?,
    private val originalUrl: String?,
) {
    fun toSManga(lang: String, imgUrl: String) = SManga(
        url = "/titles/$id",
        title = getSelectedLanguage(lang, engName, name),
        thumbnailUrl = "$imgUrl/$coverImg",
        description = description.escapeMarkdown(),
        altTitles = listOfNotNull(name, engName, originalName),
        stats = SManga.Stats(
            views = viewsCount?.toLong(),
            likes = likesCount?.toLong(),
            followers = bookmarksCount?.toLong(),
        ),
        genres = buildList {
            ageLimit?.takeIf { it != 0 }?.let { add("$it+") }
            genres?.map { it.name }?.let { addAll(it) }
            tags?.map { it.name }?.let { addAll(it) }
        },
        author = writers?.joinToString { it.name },
        artist = painters?.joinToString { it.name },
        status = translationStatus.toStatus(),
        banner = bgImg.takeIf { it.isNotEmpty() }?.let { "$imgUrl/$it" },
        extraInfo = listOf(
            SManga.ExtraInfo(
                "Статус тайтлу",
                when (status.lowercase()) {
                    "coming_soon" -> "Скоро"
                    "ongoing" -> "Видається"
                    "paused" -> "Призупинено"
                    "finished" -> "Завершено"
                    else -> "Невідомо"
                },
            ),
            SManga.ExtraInfo(
                "Прогрес перекладу",
                buildString {
                    append(chaptersCount)
                    append("/")
                    if ((totalChapterCount ?: 0) > 0) append(totalChapterCount) else append("-")
                },
            ),
        ),
        externalLinks = listOfNotNull(
            originalUrl?.let { SManga.ExternalLink("Оригінал", it) },
        ),
    )
}

@Serializable
class ChapterResponseItem(
    private val createdAt: Long?,
    val id: Int,
    val name: String?,
    val pages: List<Page>?,
    private val titleId: Int?,
    private val publisher: Publisher?,
    private val viewsCount: Int?,
    private val likesCount: Int?,
) {
    fun toSChapter() = SChapter(
        url = "/titles/$titleId/$id",
        name = StringProcessor.format(name),
        dateUpload = createdAt?.times(1000L) ?: 0L,
        scanlators = listOfNotNull(publisher?.name),
        number = StringProcessor.number(name),
        stats = SChapter.Stats(views = viewsCount?.toLong(), likes = likesCount?.toLong()),
    )
}

@Serializable
class Page(
    val order: Int,
    val content: String,
)

@Serializable
class Publisher(
    val name: String?,
)

@Serializable
class NameList(
    val name: String,
)
