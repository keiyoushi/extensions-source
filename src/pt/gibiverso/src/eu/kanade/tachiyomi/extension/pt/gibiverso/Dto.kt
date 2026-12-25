package eu.kanade.tachiyomi.extension.pt.gibiverso

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

private fun String.resolveCover(baseUrl: String) = takeIf { it.isNotEmpty() }?.let { baseUrl.toHttpUrl().resolve(it)?.toString() }

@Serializable
class SearchDto(
    val series: List<SeriesItemDto>,
)

@Serializable
class LandingDto(
    val recentSeries: List<SeriesItemDto>,
    val categories: List<CategoryDto>,
)

@Serializable
class CategoryDto(
    val slug: String,
    val name: String,
)

@Serializable
class FacetsResultDto(
    val facets: FacetsDto,
)

@Serializable
class FacetsDto(
    val genres: List<FacetDto>,
    val publishers: List<FacetDto>,
)

@Serializable
class FacetDto(
    val name: String,
)

@Serializable
class FilterData(
    val categories: List<Pair<String, String>>,
    val genres: List<String>,
    val publishers: List<String>,
)

@Serializable
class SeriesItemDto(
    private val seriesId: String,
    private val name: String,
    private val coverUrl: String?,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = seriesId.ifEmpty {
            baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("app/catalogo")
                .addQueryParameter("series", name)
                .build()
                .let { "${it.encodedPath}?${it.encodedQuery}" }
        }
        title = name
        thumbnailUrl = coverUrl?.resolveCover(baseUrl)
    }
}

@Serializable
class SeriesDto(
    private val id: String,
    private val name: String,
    private val categoryName: String?,
    private val coverUrl: String?,
    private val synopsis: String?,
    private val publicationYear: Int?,
    private val publisher: String?,
    private val genres: List<String>,
    private val creators: List<CreatorDto>,
    private val characters: List<String>,
    val issues: List<IssueDto>,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = id
        title = name
        thumbnailUrl = coverUrl?.resolveCover(baseUrl)
        author = creators.filter { it.role == "writer" }.map { it.name }.distinct().joinToString().ifEmpty { null }
        artist = creators.filter { it.role == "artist" }.map { it.name }.distinct().joinToString().ifEmpty { null }
        genres = (listOfNotNull(categoryName) + this@SeriesDto.genres).distinct()
        originalLanguage = when (categoryName?.lowercase()) {
            "mangás" -> "ja"
            "manhwas" -> "ko"
            "manhuas" -> "zh"
            else -> null
        }
        description = MarkdownDescription.Builder()
            .description(synopsis)
            .build()
        extraInfo = listOf(
            SManga.ExtraInfo("Ano", publicationYear?.toString()),
            SManga.ExtraInfo("Editora", publisher),
            SManga.ExtraInfo("Personagens", characters),
        )
    }
}

@Serializable
class CreatorDto(
    val name: String,
    val role: String,
)

@Serializable
class IssueDto(
    private val readerId: String,
    private val title: String,
    private val issueNumber: Int?,
    private val access: AccessDto,
) {
    val isLocked get() = access.level == "locked"

    fun toSChapter() = SChapter.create().apply {
        url = readerId
        name = title
        contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open
        issueNumber?.let { number = it.toDouble() }
    }
}

@Serializable
class AccessDto(
    val level: String,
)

@Serializable
class EditionDto(
    val seriesId: String?,
)

@Serializable
class SeriesIssuesDto(
    val issues: List<SearchIssueDto>,
    val issuesTotal: Int,
)

@Serializable
class SearchIssueDto(
    private val id: String,
    private val title: String,
    private val issueNumber: Int?,
    val seriesId: String,
    private val category: String?,
    private val coverUrl: String?,
    private val genres: List<String>,
    private val creators: List<String>,
    private val publisher: String?,
    private val updatedAt: String,
) {
    fun toSManga(mangaUrl: String, name: String, baseUrl: String) = SManga.create().apply {
        url = mangaUrl
        title = name
        thumbnailUrl = coverUrl?.resolveCover(baseUrl)
        author = creators.distinct().joinToString().ifEmpty { null }
        genres = (listOfNotNull(category) + this@SearchIssueDto.genres).distinct()
        extraInfo = listOf(SManga.ExtraInfo("Editora", publisher))
    }

    fun toSChapter() = SChapter.create().apply {
        url = id
        name = title
        issueNumber?.let { number = it.toDouble() }
        dateUpload = Instant.tryParse(updatedAt)
    }
}

@Serializable
class PagesDto(
    private val pageCount: Int,
    private val pageLimit: Int?,
) {
    val count get() = pageLimit?.coerceAtMost(pageCount) ?: pageCount
}

@Serializable
class ErrorDto(
    val error: String?,
)

@Serializable
class TokenDto(
    val jwt: String,
)

@Serializable
class JwtDto(
    val sid: String,
)
