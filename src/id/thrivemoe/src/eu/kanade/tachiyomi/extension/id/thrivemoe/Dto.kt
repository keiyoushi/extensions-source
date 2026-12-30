package eu.kanade.tachiyomi.extension.id.thrivemoe

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.time.Instant

@Serializable
class HomeDto(
    val terpopuler: List<MangaDto>,
    val terbaru: List<MangaDto>,
)

@Serializable
class SearchDto(val res: List<MangaDto>)

@Serializable
class GenreDto(
    val data: List<MangaDto>,
    val page: Int,
    val maxPage: Int,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
class MangaDto(
    // Recommendations name it manga_id
    @JsonNames("manga_id") private val id: String,
    private val title: String,
    private val cover: String?,
    private val tags: List<String>?,
) {
    fun toSManga(cdnUrl: String) = SManga(
        url = id,
        title = title,
        thumbnailUrl = cover?.let { coverUrl(it, cdnUrl) },
        genres = tags.orEmpty(),
    )
}

@Serializable
class TitleDto(
    val rec: List<MangaDto>,
    private val id: String,
    private val title: String,
    @SerialName("alt_title") private val altTitle: String,
    private val desc: Map<String, String>,
    @SerialName("desc_ID") private val descId: String,
    private val image: String,
    private val status: String,
    private val demographic: String?,
    private val language: String,
    private val author: List<String>,
    private val artist: List<String>,
    private val tags: List<String>,
    @SerialName("chapterlist") val chapters: List<ChapterDto>,
) {
    fun toSManga(cdnUrl: String) = SManga(
        url = id,
        title = title,
        thumbnailUrl = coverUrl(image, cdnUrl),
        author = author.takeIf { it.isNotEmpty() }?.joinToString(),
        artist = artist.takeIf { it.isNotEmpty() }?.joinToString(),
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        genres = (listOfNotNull(TYPES[language], demographic?.replaceFirstChar(Char::uppercase)) + tags),
        originalLanguage = when (language) {
            "" -> null
            "zh-hk" -> "zh-HK"
            else -> language
        },
        altTitles = listOf(altTitle),
        externalLinks = listOf(SManga.ExternalLink("MangaDex", "https://mangadex.org/title/$id")),
        description = MarkdownDescription.Builder()
            .description(descId.ifEmpty { desc["en"] })
            .build(),
        initialized = true,
    )

    companion object {
        private val TYPES = mapOf("ja" to "Manga", "ko" to "Manhwa", "zh" to "Manhua", "zh-hk" to "Manhua")
    }
}

@Serializable
class ChapterDto(
    @SerialName("chapter_id") private val chapterId: String,
    @SerialName("chapter_number") private val chapterNumber: String?,
    @SerialName("chapter_title") private val chapterTitle: String?,
    private val scanlator: String?,
    @SerialName("created_at") private val createdAt: String,
) {
    fun toSChapter() = SChapter(
        url = chapterId,
        name = listOfNotNull(
            chapterNumber?.takeIf { it.isNotEmpty() }?.let { "Chapter $it" },
            chapterTitle?.takeIf { it.isNotEmpty() },
        ).joinToString(" - ").ifEmpty { "Oneshot" },
        number = chapterNumber?.toDoubleOrNull() ?: Double.NaN,
        scanlators = listOfNotNull(scanlator?.takeIf { it.isNotEmpty() }),
        dateUpload = Instant.tryParse(createdAt),
    )
}

@Serializable
class ReadDto(
    @SerialName("manga_id") val mangaId: String,
    private val prefix: String?,
    private val image: List<String>,
) {
    // The site reader's rule: MangaDex page hosts move to the CDN, file names go under the prefix
    fun imageUrls(cdnUrl: String): List<String> {
        val cdn = cdnUrl.toHttpUrl()
        return image.map { page ->
            val url = page.toHttpUrlOrNull()
            when {
                url == null -> cdn.newBuilder().addPathSegment("data").addPathSegment(prefix!!).addPathSegment(page).build()
                url.host in MANGADEX_HOSTS -> url.newBuilder().host(cdn.host).build()
                else -> url
            }.toString()
        }
    }

    companion object {
        private val MANGADEX_HOSTS = setOf("uploads.mangadex.org", "cmdxd98sb0x3yprd.mangadex.network")
    }
}

// MangaDex cover paths at the size the site shows on its series page
private fun coverUrl(url: String, cdnUrl: String) = cdnUrl.toHttpUrl().newBuilder()
    .encodedPath(url.toHttpUrl().encodedPath + ".512.jpg")
    .toString()
