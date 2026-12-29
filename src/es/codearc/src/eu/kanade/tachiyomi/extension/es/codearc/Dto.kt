package eu.kanade.tachiyomi.extension.es.codearc

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class SearchResponseDto(
    val items: List<SearchItemDto>,
)

@Serializable
class SearchItemDto(
    private val slug: String,
    private val titulo: String,
    private val portada: String?,
) {
    fun toSManga() = SManga(
        url = "/$slug",
        title = titulo,
        thumbnailUrl = portada,
    )
}

@Serializable
class RelatedItemDto(
    private val href: String,
    private val portada: String,
    private val titulo: String,
) {
    fun toSManga() = SManga(
        url = href.toHttpUrl().encodedPath,
        title = titulo,
        thumbnailUrl = portada,
    )
}

@Serializable
class PageDto(
    val orden: Int,
    @SerialName("imagen_url") val imagenUrl: String,
)

@Serializable
class ReaderPagesDto(
    val items: List<PageDto>,
    val total: Int,
)

@Serializable
class DetailsResponseDto(
    private val mangaSlugValue: String,
    private val titulo: String,
    private val portadaUrl: String,
    private val estadoKey: String,
    private val artistaData: List<NameDto>,
    private val tagsData: List<NameDto>,
    private val sipnosis: String,
    private val chapters: List<ChapterDto>,
) {
    fun toSManga(url: String, baseUrl: String): SManga {
        val domain = baseUrl.toHttpUrl().topPrivateDomain()!!
        val artists = artistaData.joinToString { it.name }.ifEmpty { null }
        return SManga(
            url = url,
            title = titulo,
            thumbnailUrl = HttpUrl.Builder()
                .scheme("https")
                .apply {
                    if (portadaUrl.startsWith("r2://data/")) {
                        host("data.$domain").addPathSegments(portadaUrl.removePrefix("r2://data/"))
                    } else {
                        host("cdn.$domain").addPathSegments(portadaUrl.removePrefix("/uploads/"))
                    }
                }
                .build()
                .toString(),
            artist = artists,
            author = artists,
            status = when (estadoKey) {
                "FINALIZADO" -> SManga.Status.COMPLETED
                "EN_EMISION" -> SManga.Status.ONGOING
                else -> SManga.Status.UNKNOWN
            },
            description = MarkdownDescription.Builder().description(sipnosis).build(),
            genres = tagsData.map { it.name },
        )
    }

    fun toSChapterList() = chapters.map { chapter ->
        SChapter(
            url = "/reader/$mangaSlugValue/${chapter.numero}/cascade",
            name = chapter.titulo?.takeUnless { it == titulo } ?: "Capítulo ${chapter.numero}",
            number = chapter.numero.toDoubleOrNull() ?: Double.NaN,
            dateUpload = Instant.tryParse(chapter.createdAt),
        )
    }
}

@Serializable
class NameDto(val name: String)

@Serializable
class ChapterDto(
    val numero: String,
    val titulo: String?,
    @SerialName("created_at") val createdAt: String,
)
