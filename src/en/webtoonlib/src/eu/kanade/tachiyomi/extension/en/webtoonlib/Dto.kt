package eu.kanade.tachiyomi.extension.en.webtoonlib

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class SeriesList(
    val items: List<Series>,
    val total: Int,
)

@Serializable
class Series(
    val id: String,
    private val slug: String,
    private val title: String,
    private val cover: String? = null,
    private val author: String? = null,
    private val artist: String? = null,
    private val alternativeTitle: String? = null,
    private val description: String? = null,
    private val detailedSummary: String? = null,
    private val detailedSummaryHasSpoiler: Boolean = false,
    private val publisher: String? = null,
    private val rating: Double? = null,
    val isAdult: Boolean = false,
    private val genres: List<String> = emptyList(),
    private val status: String? = null,
    private val type: String? = null,
    private val malId: Long? = null,
    private val mangaBakaId: Long? = null,
    val publisherGroup: PublisherGroup? = null,
) {
    fun toSManga(): SManga {
        val summary = detailedSummary.takeUnless { detailedSummaryHasSpoiler } ?: description
        return SManga(
            url = slug,
            title = title,
            altTitles = listOfNotNull(alternativeTitle),
            thumbnailUrl = cover,
            artist = artist,
            author = author,
            status = when (status) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            rating = SManga.Rating.of(rating?.takeIf { it > 0 }, max = 10),
            description = MarkdownDescription.Builder()
                .description(summary?.let { Jsoup.parseBodyFragment(it).body() })
                .build(),
            genres = (listOfNotNull(type) + genres + listOfNotNull("Adult".takeIf { isAdult })).distinct(),
            externalLinks = listOf(
                SManga.ExternalLink("MangaBaka", mangaBakaId?.let { "https://mangabaka.org/$it" }),
                SManga.ExternalLink("MyAnimeList", malId?.let { "https://myanimelist.net/manga/$it" }),
            ),
            extraInfo = listOf(SManga.ExtraInfo("Publisher", publisher)),
            trackers = SManga.Trackers(
                mangaBaka = mangaBakaId?.toString(),
                myAnimeList = malId?.toString(),
            ),
        )
    }
}

@Serializable
class PublisherGroup(val name: String)

@Serializable
class ChapterList(
    val items: List<Chapter>,
    val totalPages: Int,
)

@Serializable
class Chapter(
    private val chapterKey: String,
    private val chapterNo: Double,
    private val label: String,
    private val publisherLabel: String? = null,
    private val episodeTitleEn: String? = null,
    private val releaseDate: String? = null,
    private val translation: Translation? = null,
) {
    fun toSChapter(slug: String, group: String?): SChapter {
        val numberString = publisherLabel ?: "Chapter $label"

        return SChapter(
            url = "$slug/$chapterKey",
            name = when {
                episodeTitleEn == null || episodeTitleEn in numberString -> numberString
                episodeTitleEn.startsWith(numberString) -> episodeTitleEn
                else -> "$numberString: $episodeTitleEn"
            },
            // chapterNo is a running count that drifts from the labels
            number = CHAPTER_NUMBER.find(numberString)?.groupValues?.get(1)?.toDouble() ?: chapterNo,
            scanlators = listOfNotNull(if (translation?.isOfficial == false) "WebtoonLib AI" else group),
            dateUpload = Instant.tryParse(releaseDate),
        )
    }
}

private val CHAPTER_NUMBER = Regex("""Chapter\s+(\d+(?:\.\d+)?)""")

@Serializable
class Translation(val isOfficial: Boolean)

@Serializable
class Reader(
    val chapterType: String,
    val pages: List<String>,
    val manifestUrl: String? = null,
    private val readerAccessRequired: Boolean = false,
) {
    val needsAccess get() = readerAccessRequired && pages.isEmpty() && manifestUrl == null
}

@Serializable
class Manifest(
    val sourceLanguage: String,
    val pages: List<ManifestPage>,
)

@Serializable
class ManifestPage(
    val cleanImageUrl: String,
    val originalImageUrl: String,
    val bubbles: List<Bubble>,
)

@Serializable
class Bubble(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val text: String,
    val fontSize: Float? = null,
    val color: String? = null,
    val textAlign: String? = null,
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val lineHeight: Float? = null,
    val letterSpacing: Float? = null,
    val strokeColor: String? = null,
    val strokeWidth: Float? = null,
    val rotation: Float? = null,
)

@Serializable
class SearchAccess(
    val challengeRequired: Boolean,
    val siteKey: String,
)

@Serializable
class ReaderAccess(
    val enabled: Boolean,
    val verified: Boolean,
    val siteKey: String?,
)

@Serializable
class TurnstileVerification(private val token: String)

@Serializable
class FilterData(
    val types: List<FilterOption>,
    val statuses: List<FilterOption>,
    val genres: List<FilterOption>,
)

@Serializable
class FilterOption(
    val name: String,
    val value: String,
)
