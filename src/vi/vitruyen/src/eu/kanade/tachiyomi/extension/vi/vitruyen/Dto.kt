package eu.kanade.tachiyomi.extension.vi.vitruyen

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class ListingResponse(
    val page: Int,
    @SerialName("total_pages") val totalPages: Int,
    val items: List<BrowseItem>,
    @SerialName("filter_options") val filterOptions: FilterOptions = FilterOptions(),
)

@Serializable
class SearchResponse(
    val page: Int,
    @SerialName("total_pages") val totalPages: Int,
    val items: List<BrowseItem>,
)

@Serializable
class FilterOptions(
    val categories: List<Option> = emptyList(),
    val translators: List<Option> = emptyList(),
    val schedules: List<Option> = emptyList(),
)

@Serializable
class Option(
    val name: String,
    val slug: String,
)

@Serializable
class BrowseItem(
    private val slug: String,
    private val name: String,
    private val image: String?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = name,
        thumbnailUrl = image,
    )
}

@Serializable
class MangaDetails(
    private val slug: String,
    private val name: String,
    private val nameOther: String?,
    private val image: String?,
    @SerialName("image_horizon") private val bannerImage: String?,
    private val descriptionHtml: String?,
    @SerialName("description") private val summary: String?,
    private val view: Long?,
    private val isCompleted: Boolean?,
    private val isAdult: Boolean?,
    private val translators: List<Translator> = emptyList(),
    private val categories: List<Option> = emptyList(),
    val related: List<BrowseItem> = emptyList(),
    val chapters: List<ChapterItem> = emptyList(),
    val currentChapterContent: ChapterContent?,
) {
    fun translatorNames(): List<String> = translators.map { it.name }.filter { it.isNotBlank() }

    fun toSManga(baseUrl: String): SManga {
        val genreNames = categories.map { it.name }
        val descriptionText = (descriptionHtml?.takeIf { it.isNotBlank() } ?: summary?.takeIf { it.isNotBlank() })
            ?.let { html -> MarkdownDescription.Builder().description(Jsoup.parseBodyFragment(html, baseUrl).body()).build() }
        return SManga(
            url = slug,
            title = name,
            altTitles = listOfNotNull(nameOther?.trim()?.takeIf { it.isNotEmpty() && it != name }),
            thumbnailUrl = image,
            banner = bannerImage?.takeIf { it.isNotBlank() },
            status = when (isCompleted) {
                true -> SManga.Status.COMPLETED
                false -> SManga.Status.ONGOING
                null -> SManga.Status.UNKNOWN
            },
            originalLanguage = categories.firstNotNullOfOrNull { comicTypeLanguage(it.slug) },
            contentRating = if (isAdult == true) SManga.ContentRating.Adults else null,
            description = descriptionText,
            genres = genreNames,
            stats = SManga.Stats(views = view),
            extraInfo = listOfNotNull(
                SManga.ExtraInfo("Nhóm dịch", translatorNames()),
            ),
        )
    }
}

@Serializable
class Translator(
    val name: String,
)

@Serializable
class ChapterItem(
    val name: String,
    val readUrl: String,
    val publishedAt: String?,
    private val view: Long?,
    private val isLocked: Boolean?,
    private val canRead: Boolean?,
    private val freeAt: String?,
) {
    private fun resolveContentAccess(): SChapter.ContentAccess = when {
        isLocked != true && canRead != false -> SChapter.ContentAccess.Open
        else -> freeAt?.let { Instant.parseOrNull(it) }
            ?.let { SChapter.ContentAccess.Scheduled(it) }
            ?: SChapter.ContentAccess.Locked
    }

    fun toSChapter(scanlators: List<String>) = SChapter(
        url = readUrl.trim('/'),
        name = name,
        scanlators = scanlators,
        dateUpload = Instant.tryParse(publishedAt),
        contentAccess = resolveContentAccess(),
        stats = SChapter.Stats(views = view),
    )
}

@Serializable
class ChapterContent(
    val content: List<String> = emptyList(),
)
