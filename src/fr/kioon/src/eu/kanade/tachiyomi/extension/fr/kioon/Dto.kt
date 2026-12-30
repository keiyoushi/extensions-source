package eu.kanade.tachiyomi.extension.fr.kioon

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jsoup.Jsoup

@Serializable
class CatalogueDto(val series: List<SeriesDto>)

@Serializable
class SeriesDto(
    private val title: String,
    private val slug: String,
    @SerialName("poster_url") private val posterUrl: String,
    @SerialName("author_list") private val authorList: String,
    val date: String,
    val year: Int,
) {
    fun matches(query: String) = title.contains(query, ignoreCase = true) || authorList.contains(query, ignoreCase = true)

    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = posterUrl,
    )
}

@Serializable
class SeriesPageDto(val serie: SeriesDetailsDto)

@Serializable
class SeriesDetailsDto(
    private val title: String,
    private val slug: String,
    @SerialName("poster_url") private val posterUrl: String,
    @SerialName("author_list") private val authorList: String,
    private val synopsis: String,
    private val scenariste: String,
    private val dessinateur: String,
    private val traducteur: String,
    private val collection: String,
    private val format: String,
    private val status: Int,
    @SerialName("is_adult") private val isAdult: Boolean,
    @SerialName("volumes_fr") private val frenchVolumes: Int,
    @SerialName("volumes_jp") private val japaneseVolumes: Int,
    @SerialName("market_url") private val marketUrl: String,
    private val volumes: List<VolumeDto>,
    private val trailers: List<TrailerDto>,
    private val previews: List<PreviewDto>,
    @SerialName("series_other") val related: List<SeriesDto>,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = posterUrl,
        author = scenariste.ifEmpty { authorList },
        artist = dessinateur.ifEmpty { authorList },
        description = MarkdownDescription.Builder()
            .description(Jsoup.parseBodyFragment(synopsis).body(), keepNewlines = true)
            .build(),
        genres = listOf(collection),
        status = when {
            status == 0 -> SManga.Status.ONGOING
            japaneseVolumes > frenchVolumes -> SManga.Status.PUBLISHING_FINISHED
            else -> SManga.Status.COMPLETED
        },
        contentRating = if (isAdult) SManga.ContentRating.Adults else null,
        readingMode = if (slug in LEFT_TO_RIGHT_SERIES) SManga.ReadingMode.LeftToRight else SManga.ReadingMode.RightToLeft,
        externalLinks = listOf(
            SManga.ExternalLink("Acheter", marketUrl),
            SManga.ExternalLink("Trailer", trailers.firstOrNull()?.youtubeUrl),
        ),
        extraInfo = listOf(
            SManga.ExtraInfo("Traduction", traducteur),
            SManga.ExtraInfo("Parution en France", volumes.minOfOrNull { it.date }?.substringBefore("-")),
            SManga.ExtraInfo("Format", format),
            SManga.ExtraInfo("Volumes au Japon", japaneseVolumes.takeIf { it > 0 }?.toString()),
            SManga.ExtraInfo("Volumes en France", frenchVolumes.takeIf { it > 0 }?.toString()),
        ),
    )

    fun toSChapterList() = previews.map { it.toSChapter(slug) }.asReversed()
}

@Serializable
class VolumeDto(val date: String)

@Serializable
class TrailerDto(@SerialName("youtube_url") val youtubeUrl: String)

@Serializable
class PreviewDto(
    private val label: String,
    @SerialName("volume_id") private val volumeId: Int?,
) {
    fun toSChapter(slug: String) = SChapter(
        url = volumeId?.toString() ?: slug,
        name = if (volumeId == null) "Extrait" else "Extrait — $label",
        number = null,
        memo = buildJsonObject {
            put("slug", slug)
            volumeId?.let { put("volume", it) }
        },
    )
}

@Serializable
class ReaderDto(private val images: List<ImageDto>) {
    fun toPageList() = images.mapIndexed { index, image -> Page(index, imageUrl = image.url) }
}

@Serializable
class ImageDto(@SerialName("image") val url: String)

// Hardcoded the same way in the site's reader; its `sens_francais` field is always false
private val LEFT_TO_RIGHT_SERIES = setOf(
    "histoires-sans-fin",
    "l-hotel-de-l-autre-monde",
    "les-temps-retrouves",
    "momo-et-le-messager-du-soleil",
)
