package eu.kanade.tachiyomi.extension.es.lmtoonline

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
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
        thumbnail_url = coverImage
        genre = buildList {
            add(type?.replaceFirstChar { it.uppercase() })
            this@Manga.genres?.let { addAll(it) }
        }.joinToString()
        this@Manga.author?.let { author = it }
        this@Manga.artist?.let { artist = it }
        status = parseStatus(this@Manga.status)
        initialized = true
    }

    private fun parseStatus(text: String?): Int = when (text?.lowercase()) {
        "ongoing" -> SManga.ONGOING
        "completed" -> SManga.COMPLETED
        "paused" -> SManga.ON_HIATUS
        else -> SManga.UNKNOWN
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
        date_upload = Instant.tryParse(createdAt)
    }
}

@Serializable
class ChapterPages(
    val chapter: Chapter,
)
