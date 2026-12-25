package eu.kanade.tachiyomi.extension.ja.mokuro

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class LibraryDto(
    val series: List<LibrarySeriesDto> = emptyList(),
)

@Serializable
class LibrarySeriesDto(
    val name: String,
    val cover: String? = null,
)

@Serializable
class LibrarySeriesDetailDto(
    val volumes: List<LibraryVolumeDto> = emptyList(),
)

@Serializable
class LibraryVolumeDto(
    val cover: String? = null,
)

@Serializable
class CatalogDto(
    val series: List<CatalogSeriesDto>,
)

@Serializable
class CatalogSeriesDto(
    @SerialName("series_title") val seriesTitle: String,
    @SerialName("external_ids") private val externalIds: ExternalIdsDto? = null,
    private val titles: TitlesDto? = null,
    private val synonyms: List<String> = emptyList(),
    val tag: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
) {
    fun displayTitle(pref: String = "native"): String {
        val base = when (pref) {
            "english" -> titles?.english ?: titles?.romaji ?: titles?.native ?: seriesTitle
            "romaji" -> titles?.romaji ?: titles?.english ?: titles?.native ?: seriesTitle
            "folder" -> seriesTitle
            else -> titles?.native ?: titles?.romaji ?: titles?.english ?: seriesTitle
        }
        if (tag.isNullOrBlank()) return base
        val stripped = stripOuterBrackets(tag)
        return if (stripped.isNotBlank()) "$base ($stripped)" else base
    }

    fun matches(query: String, pref: String = "native"): Boolean {
        val q = query.trim()
        return displayTitle(pref).contains(q, ignoreCase = true) ||
            seriesTitle.contains(q, ignoreCase = true) ||
            (titles?.native?.contains(q, ignoreCase = true) == true) ||
            (titles?.romaji?.contains(q, ignoreCase = true) == true) ||
            (titles?.english?.contains(q, ignoreCase = true) == true) ||
            synonyms.any { it.contains(q, ignoreCase = true) }
    }

    fun toSManga(pref: String = "native", coverUrl: String? = null): SManga = SManga(
        url = seriesTitle,
        title = displayTitle(pref),
        thumbnailUrl = coverUrl,
    )

    fun fillDetails(manga: SManga, pref: String = "native", coverUrl: String? = null) {
        manga.title = displayTitle(pref)
        manga.genres = listOfNotNull(tag)
        coverUrl?.let { manga.thumbnailUrl = it }
        manga.description = null
        manga.altTitles = (listOfNotNull(titles?.english, titles?.romaji, titles?.native) + synonyms).distinct().filter { it != manga.title }
        manga.externalLinks = listOf(
            SManga.ExternalLink("AniList", externalIds?.anilist?.let { "https://anilist.co/manga/$it" }),
            SManga.ExternalLink("MyAnimeList", externalIds?.mal?.let { "https://myanimelist.net/manga/$it" }),
        )
        manga.trackers = SManga.Trackers(aniList = externalIds?.anilist?.toString(), myAnimeList = externalIds?.mal?.toString())
    }
}

@Serializable
class ExternalIdsDto(
    val anilist: Int? = null,
    val mal: Int? = null,
)

@Serializable
class TitlesDto(
    val native: String? = null,
    val romaji: String? = null,
    val english: String? = null,
)

@Serializable
class SeriesDetailDto(
    @SerialName("series_title") val seriesTitle: String,
    private val titles: TitlesDto? = null,
    val volumes: List<VolumeDto> = emptyList(),
) {
    fun displayTitle(): String = titles?.native ?: titles?.romaji ?: titles?.english ?: seriesTitle
}

@Serializable
class VolumeDto(
    @SerialName("volume_title") val volumeTitle: String,
    @SerialName("mokuro_modified") private val mokuroModified: Long? = null,
) {
    fun toSChapter(seriesTitle: String) = SChapter(
        url = "$seriesTitle|$volumeTitle",
        name = volumeTitle,
        number = chapterNumberRegex.findAll(volumeTitle).lastOrNull()?.value?.toDoubleOrNull() ?: Double.NaN,
        dateUpload = mokuroModified?.times(1000L) ?: 0L,
    )
}

@Serializable
class MokuroDto(
    val pages: List<MokuroPageDto>,
)

@Serializable
class MokuroPageDto(
    @SerialName("img_path") val imgPath: String,
)

@Serializable
class ImageRequest(
    val name: String,
    val offset: Long,
    val compressedSize: Long,
    val method: Int,
)

private val chapterNumberRegex = """(\d+(\.\d+)?)""".toRegex()

// Mirrors catalog.js stripOuterBracketPair: strips exactly one surrounding bracket pair.
private val bracketPairs = listOf('(' to ')', '[' to ']', '（' to '）', '【' to '】')

private fun stripOuterBrackets(value: String): String {
    for ((open, close) in bracketPairs) {
        if (value.length > 1 && value.first() == open && value.last() == close) {
            return value.substring(1, value.length - 1).trim()
        }
    }
    return value
}
