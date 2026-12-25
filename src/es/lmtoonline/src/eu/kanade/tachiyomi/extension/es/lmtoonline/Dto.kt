package eu.kanade.tachiyomi.extension.es.lmtoonline

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.string
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class CatalogDto(
    val mangas: List<MangaDto>,
    private val total: Int,
    private val page: Int,
    private val pageSize: Int,
) {
    val hasNextPage get() = page * pageSize < total
}

@Serializable
class ScanDto(
    val slug: String,
    val name: String,
)

@Serializable
class ScanPageDto(
    val projects: List<ProjectDto>,
)

@Serializable
class ProjectDto(
    private val slug: String,
    private val title: String,
    private val coverImage: String?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = coverImage,
    )
}

@Serializable
class MangaPageDto(
    val manga: MangaDto,
    val chapters: List<ChapterDto>,
)

@Serializable
class MangaDto(
    private val slug: String,
    private val title: String,
    private val alternativeTitles: List<String>?,
    private val description: String?,
    private val coverImage: String?,
    private val isAdult: Boolean,
    private val type: String,
    private val status: String,
    private val demographic: String?,
    private val genres: List<String>,
    private val author: String?,
    private val rating: Double?,
    private val totalViews: Long?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        altTitles = alternativeTitles.orEmpty(),
        thumbnailUrl = coverImage,
        author = author,
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "paused" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = when (type) {
            "manga" -> "ja"
            "manhua" -> "zh"
            else -> null
        },
        contentRating = if (isAdult) SManga.ContentRating.Adults else null,
        rating = SManga.Rating.of(rating, max = 10),
        description = MarkdownDescription.Builder().description(description?.takeIf { it != "Sin descripción." }).build(),
        genres = listOfNotNull(
            TYPES.find { it.second == type }?.first,
            demographic?.replaceFirstChar(Char::uppercase),
            "+18".takeIf { isAdult },
        ) + genres,
        updateStrategy = if (type == "oneshot") UpdateStrategy.ONLY_FETCH_ONCE else UpdateStrategy.ALWAYS_UPDATE,
        stats = SManga.Stats(views = totalViews),
    )
}

@Serializable
class ChapterDto(
    private val slug: String,
    private val number: Double,
    private val title: String?,
    private val groupNames: List<String>,
    private val versions: List<VersionDto>,
) {
    fun toSChapters(mangaSlug: String) = versions.mapIndexed { index, version ->
        SChapter(
            url = "$mangaSlug/$slug" + if (index == 0) "" else "?scan=${version.id}",
            name = buildString {
                append("Capítulo ", number.toString().removeSuffix(".0"))
                if (!title.isNullOrEmpty()) append(": ", title)
            },
            number = number,
            // A reference to groupNames when both lists are the same
            scanlators = (version.contributorGroupNames as? JsonArray)?.map { it.string } ?: groupNames,
            dateUpload = Instant.tryParse(version.publishedAt),
            thumbnail = version.spoilerImage?.let { SChapter.Thumbnail(it) },
            stats = SChapter.Stats(views = version.views),
            // Chapters with several versions redirect to the series without scan
            memo = buildJsonObject { if (index == 0) put("scan", version.id) },
        )
    }
}

@Serializable
class VersionDto(
    val id: String,
    val contributorGroupNames: JsonElement,
    val publishedAt: String?,
    val spoilerImage: String?,
    val views: Long?,
)

@Serializable
class ReaderDto(
    val pages: List<String>,
)
