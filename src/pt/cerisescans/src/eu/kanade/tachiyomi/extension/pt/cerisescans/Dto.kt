package eu.kanade.tachiyomi.extension.pt.cerisescans

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class ComicListDto(
    private val data: List<ComicDto>,
    private val totalPages: Int,
) {
    fun toMangasPage(page: Int, baseUrl: String) = MangasPage(
        // The site's novels are text
        data.filter { it.type != "novel" }.map { it.toSManga(baseUrl) },
        hasNextPage = page < totalPages,
    )
}

@Serializable
class ComicDto(
    private val slug: String,
    private val title: String,
    val type: String?,
    private val coverImage: String?,
    private val featuredImage: String?,
    private val author: String?,
    private val artist: String?,
    private val description: String?,
    private val notice: String?,
    private val genres: List<String>?,
    private val status: String?,
    private val views: Long?,
    private val rating: String?,
    @SerialName("is_18_plus") private val is18Plus: Boolean?,
    val lastChapters: List<ChapterDto>,
) {
    fun toSManga(baseUrl: String): SManga {
        val siteUrl = baseUrl.toHttpUrl()
        return SManga(
            url = slug,
            title = title.trim(),
            thumbnailUrl = coverImage?.let { siteUrl.resolve(it)?.toString() },
            banner = featuredImage?.takeIf { it.isNotEmpty() }?.let { siteUrl.resolve(it)?.toString() },
            author = author.takeUnless { it in UNKNOWN_CREDITS },
            artist = artist.takeUnless { it in UNKNOWN_CREDITS },
            status = when (status) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus" -> SManga.Status.ON_HIATUS
                "cancelled" -> SManga.Status.CANCELLED
                "dropped" -> SManga.Status.DROPPED
                else -> SManga.Status.UNKNOWN
            },
            contentRating = if (is18Plus == true) SManga.ContentRating.Adults else null,
            // "0.0" before the first vote
            rating = SManga.Rating.of(rating?.toDoubleOrNull()?.takeIf { it > 0 }, 5),
            description = MarkdownDescription.Builder().description(description).build(),
            genres = genres.orEmpty(),
            extraInfo = listOf(SManga.ExtraInfo("Aviso", notice)),
            stats = SManga.Stats(views = views),
            initialized = true,
        )
    }

    companion object {
        private val UNKNOWN_CREDITS = setOf("", "Unknown", "Desconhecido")
    }
}

@Serializable
class ChapterDto(
    private val id: String,
    private val number: String,
    private val title: String,
    private val createdAt: String?,
    private val views: Long?,
) {
    fun toSChapter() = SChapter(
        url = id,
        name = title.ifBlank { "Capítulo ${number.removeSuffix(".0")}" },
        number = number.toDouble(),
        dateUpload = Instant.tryParse(createdAt),
        stats = SChapter.Stats(views = views),
    )
}

@Serializable
class GenreDto(val name: String)
