package eu.kanade.tachiyomi.extension.es.lmtoonline

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class MangaList(
    val mangas: List<Manga>,
    val total: Int,
    val pageSize: Int,
)

@Serializable
class MangaDetails(
    val manga: Manga,
)

@Serializable
class Manga(
    val slug: String,
    val title: String,
    val alternativeTitles: List<String>? = null,
    private val description: String? = null,
    private val coverImage: String? = null,
    val type: String? = null,
    val status: String? = null,
    val genres: List<String>? = null,
    val author: String? = null,
    val artist: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@Manga.title
        description = buildString {
            append(this@Manga.description)
            append("\n\n")
            if (!alternativeTitles.isNullOrEmpty()) {
                append("Nombres alternativos: ")
                append(alternativeTitles.joinToString())
            }
        }
        thumbnailUrl = coverImage
        genres = buildList {
            type?.let { add(it.replaceFirstChar { c -> c.uppercase() }) }
            this@Manga.genres?.let { addAll(it) }
        }
        this@Manga.author?.let { author = it }
        this@Manga.artist?.let { artist = it }
        status = parseStatus(this@Manga.status)
        initialized = true
    }

    private fun parseStatus(text: String?): SManga.Status = when (text?.lowercase()) {
        "ongoing" -> SManga.Status.ONGOING
        "completed" -> SManga.Status.COMPLETED
        "paused" -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }
}

@Serializable
class ChapterList(
    val chapters: List<Chapter>,
    val manga: Manga,
)

@Serializable
class Chapter(
    private val slug: String,
    private val number: Float,
    private val createdAt: String,
    val pages: List<String>? = emptyList(),
) {
    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        url = "$mangaSlug/$slug"
        name = "Cap. ${this@Chapter.number.toString().removeSuffix(".0")}"
        dateUpload = Instant.tryParse(createdAt)
    }
}

@Serializable
class ChapterPages(
    val chapter: Chapter,
)
