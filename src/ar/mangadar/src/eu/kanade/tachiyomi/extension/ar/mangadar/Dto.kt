package eu.kanade.tachiyomi.extension.ar.mangadar

import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class ListResponse<T>(
    val items: List<T>,
    private val page: Int,
    @SerialName("total_pages")
    private val totalPages: Int,
) {
    val hasNextPage get() = page < totalPages
}

@Serializable
class MangaDto(
    val id: Long,
    private val title: String,
    private val slug: String,
    @SerialName("alt_title")
    private val altTitle: String? = null,
    private val cover: String? = null,
    @SerialName("cover_hd")
    private val coverHd: String? = null,
    private val author: String? = null,
    private val artist: String? = null,
    private val type: TermDto? = null,
    private val status: TermDto? = null,
    private val genres: List<TermDto> = emptyList(),
    private val synopsis: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        memo = buildJsonObject { put(MangaDar.MANGA_ID, id) }
        title = this@MangaDto.title
        thumbnail_url = coverHd ?: cover
        author = this@MangaDto.author?.takeIf { it.isNotBlank() }
        artist = this@MangaDto.artist?.takeIf { it.isNotBlank() }
        genre = (listOfNotNull(type) + genres).joinToString { it.name }
        status = when (this@MangaDto.status?.slug) {
            "publishing" -> SManga.ONGOING
            "finished" -> SManga.COMPLETED
            "on-hiatus" -> SManga.ON_HIATUS
            "discontinued" -> SManga.CANCELLED
            else -> SManga.UNKNOWN
        }
        description = MarkdownDescription.Builder()
            .description(synopsis?.let { Jsoup.parseBodyFragment(it).body() })
            .altTitles(listOfNotNull(altTitle), "أسماء أخرى")
            .build()
    }
}

@Serializable
class TermDto(
    val id: Long,
    val name: String,
    val slug: String,
)

@Serializable
class TermsDto(
    val genres: List<TermDto>,
    val types: List<TermDto>,
    val statuses: List<TermDto>,
)

@Serializable
class ChapterDto(
    private val id: Long,
    private val number: String,
    private val date: String? = null,
    private val url: String,
    val locked: Boolean = false,
) {
    fun toSChapter() = SChapter.create().apply {
        url = "/" + this@ChapterDto.url.substringAfter("://").substringAfter("/")
        memo = buildJsonObject { put(MangaDar.CHAPTER_ID, id) }
        name = "الفصل $number"
        chapter_number = number.toFloatOrNull() ?: -1f
        date_upload = Instant.tryParse(date)
    }
}

@Serializable
class ChapterResponse(
    val chapter: ChapterPagesDto,
)

@Serializable
class ChapterPagesDto(
    val pages: List<String>,
)

fun ListResponse<MangaDto>.toMangasPage() = MangasPage(items.map { it.toSManga() }, hasNextPage)
