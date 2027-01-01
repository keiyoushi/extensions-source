package eu.kanade.tachiyomi.extension.es.lmtoonline

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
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
    val projects: List<MangaDto>,
)

@Serializable
class MangaDto(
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
    val description: String?,
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val slug: String,
    private val number: Double,
    private val title: String?,
    private val image: String?,
    private val publishedAt: String?,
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
            scanlators = version.scan?.split(" + ").orEmpty(),
            dateUpload = Instant.tryParse(publishedAt),
            thumbnail = image?.let { SChapter.Thumbnail(it) },
            // Chapters with several versions redirect to the series without scan
            memo = buildJsonObject { if (index == 0) put("scan", version.id) },
        )
    }
}

@Serializable
class VersionDto(
    val id: String,
    val scan: String?,
)

@Serializable
class ReaderDto(
    val pages: List<String>,
)
