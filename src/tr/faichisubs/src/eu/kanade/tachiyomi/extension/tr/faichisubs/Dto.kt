package eu.kanade.tachiyomi.extension.tr.faichisubs

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesDto(
    private val id: Int,
    private val apiId: Int? = null,
    private val title: String,
    private val titleTr: String? = null,
    private val displayTitle: String? = null,
    private val slug: String,
    private val coverImage: String? = null,
    private val type: String,
    private val synonyms: List<String> = emptyList(),
    val viewCount: Int = 0,
    val episodes: List<EpisodeNumberDto> = emptyList(),
) {
    val isManga get() = type == "MANGA"

    // The site's addresses end with the series' AniList id, or its own id when it has none
    val key get() = (apiId ?: id).toString()

    fun matches(query: String) = (listOfNotNull(title, titleTr) + synonyms).any { it.contains(query, ignoreCase = true) }

    fun toSManga() = SManga(
        url = "/detay/$slug-$key",
        title = shownTitle(displayTitle, title, titleTr),
        thumbnailUrl = coverImage,
    )
}

@Serializable
class EpisodeNumberDto(
    private val episodeNum: Double,
) {
    val number get() = episodeNum.toString().removeSuffix(".0")
}

@Serializable
class ChapterDataDto(
    val mangaPages: List<PageDto> = emptyList(),
    val series: SeriesDetailsDto,
)

@Serializable
class PageDto(
    val imageUrl: String,
    val pageOrder: Int,
)

@Serializable
class SeriesDetailsDto(
    private val id: Int,
    private val apiId: Int? = null,
    private val title: String,
    private val titleTr: String? = null,
    private val displayTitle: String? = null,
    private val slug: String,
    private val description: String? = null,
    private val coverImage: String? = null,
    private val genres: List<String> = emptyList(),
    private val status: String? = null,
    private val synonyms: List<String> = emptyList(),
    private val score: Int? = null,
    private val episodes: List<EpisodeDto> = emptyList(),
) {
    private val pathKey get() = "$slug-${apiId ?: id}"

    fun toSManga(): SManga {
        val shown = shownTitle(displayTitle, title, titleTr)

        return SManga(
            url = "/detay/$pathKey",
            title = shown,
            altTitles = (listOfNotNull(title, titleTr) + synonyms).filter { it != shown },
            thumbnailUrl = coverImage,
            status = when (status) {
                "RELEASING" -> SManga.Status.ONGOING
                "FINISHED" -> SManga.Status.COMPLETED
                "HIATUS" -> SManga.Status.ON_HIATUS
                "CANCELLED" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            rating = SManga.Rating.of(score, max = 100),
            description = MarkdownDescription.Builder()
                .description(description)
                .build(),
            genres = genres,
            // The site takes its entries from AniList
            trackers = SManga.Trackers(aniList = apiId?.toString()),
        )
    }

    fun toSChapters() = episodes.reversed().map { it.toSChapter(pathKey) }
}

@Serializable
class EpisodeDto(
    private val episodeNum: Double,
    private val title: String? = null,
    private val translator: String? = null,
    private val createdAt: String? = null,
) {
    fun toSChapter(pathKey: String): SChapter {
        val numberString = episodeNum.toString().removeSuffix(".0")

        return SChapter(
            url = "/oku/$pathKey/$numberString",
            name = title ?: "Bölüm $numberString",
            number = episodeNum,
            scanlators = listOfNotNull(translator),
            dateUpload = Instant.tryParse(createdAt),
        )
    }
}

// The site shows the Turkish title only for series set that way
private fun shownTitle(displayTitle: String?, title: String, titleTr: String?) = if (displayTitle == "TURKISH" && titleTr != null) titleTr else title
