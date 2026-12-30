package eu.kanade.tachiyomi.extension.es.manhwashot

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class RankingDto(
    @SerialName("all") val items: List<SimpleMangaDto>,
)

@Serializable
class SimpleMangaDto(
    private val slug: String,
    private val cover: String,
    private val title: String,
) {
    fun toSManga() = SManga(
        url = "/manga/$slug/",
        thumbnailUrl = cover,
        title = this@SimpleMangaDto.title,
    )
}

@Serializable
class MangaDto(
    val slug: String,
    val cover: String,
    val title: String,
    val type: String? = null,
    val genres: List<GenreDto> = emptyList(),
    val status: String? = null,
    val description: String? = null,
    val altTitles: String? = null,
)

@Serializable
class LibraryDto(
    @SerialName("n") private val currentPage: Int,
    @SerialName("pages") private val totalPages: Int,
    val items: List<SimpleMangaDto>,
) {
    fun hasNextPage() = currentPage < totalPages
}

@Serializable
class MangaDetailsDto(
    @SerialName("m") val manga: MangaDto,
    private val chapters: List<Double>,
    private val chDates: Map<String, Long>,
    private val chLevels: Map<String, String>,
    private val rating: RatingDto,
) {
    fun toSMangaDetails() = SManga(
        url = "/manga/${manga.slug}/",
        thumbnailUrl = manga.cover,
        title = manga.title,
        genres = buildList {
            manga.type?.let { add(it) }
            addAll(manga.genres.mapNotNull { it.name })
        },
        originalLanguage = comicTypeLanguage(manga.type),
        status = parseStatus(manga.status),
        description = MarkdownDescription.Builder()
            .description(manga.description)
            .build(),
        altTitles = manga.altTitles?.split(",").orEmpty(),
        rating = SManga.Rating.of(rating.avg, max = 5),
    )

    private fun parseStatus(status: String?): SManga.Status = when (status) {
        "on-going" -> SManga.Status.ONGOING
        "end" -> SManga.Status.COMPLETED
        "on-hold" -> SManga.Status.ON_HIATUS
        "canceled" -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }

    fun getChapters(showLocked: Boolean): List<SChapter> = chapters.mapNotNull { chapter ->
        val key = chapter.toString().removeSuffix(".0")
        val level = chLevels[key]
        if (!showLocked && level != null) return@mapNotNull null
        SChapter(
            url = "/manga/${manga.slug}/capitulo-$key/",
            number = chapter,
            dateUpload = (chDates[key] ?: 0L) * 1000L, // Dates are in seconds
            name = when (level) {
                "login" -> "Capítulo $key (Login)"
                "vip" -> "Capítulo $key (VIP)"
                "pago" -> "Capítulo $key (VIP de pago)"
                else -> "Capítulo $key"
            },
            contentAccess = when (level) {
                "login", "vip", "pago" -> SChapter.ContentAccess.Locked
                else -> SChapter.ContentAccess.Open
            },
        )
    }
}

@Serializable
class RatingDto(
    val avg: Float,
)

@Serializable
class ExplorePageDto(
    val genreList: List<GenreDto>,
)

@Serializable
class GenreDto(
    val name: String? = null,
    val slug: String? = null,
)

@Serializable
class ReaderDto(
    private val images: List<String>,
    private val pgUrls: List<String>,
    val allowed: Boolean,
    val pgKey: String? = null,
) {
    fun toPages() = (images.ifEmpty { pgUrls }).mapIndexed { index, url ->
        Page(index, imageUrl = if (images.isEmpty()) "$url#$pgKey" else url)
    }
}
