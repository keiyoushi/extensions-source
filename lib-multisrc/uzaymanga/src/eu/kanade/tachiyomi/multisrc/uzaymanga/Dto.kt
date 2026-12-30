package eu.kanade.tachiyomi.multisrc.uzaymanga

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.int
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

/** A SvelteKit page's data: [toJson] rebuilds the usual JSON from the list of its values. */
@Serializable
class SvelteData(
    private val nodes: List<SvelteNode>,
) {
    fun toJson(): JsonElement {
        // The first nodes are the site's layouts. A missing page is answered with 200 and an error node.
        val node = nodes.last()
        val values = node.data ?: error(node.error!!.message)
        return values.valueAt(0)
    }

    // Objects and lists hold the positions of their values, a date is ["Date", "2026-12-24T..."]
    private fun JsonArray.valueAt(position: Int): JsonElement = when (val value = getOrElse(position) { JsonNull }) {
        is JsonObject -> JsonObject(value.mapValues { valueAt(it.value.int) })
        is JsonArray -> if ((value.firstOrNull() as? JsonPrimitive)?.isString == true) value[1] else JsonArray(value.map { valueAt(it.int) })
        is JsonPrimitive -> value
    }
}

@Serializable
class SvelteNode(
    val data: JsonArray?,
    val error: SvelteError?,
)

@Serializable
class SvelteError(
    val message: String,
)

/** The settings the site gives its scripts. */
@Serializable
class Settings(
    @SerialName("PUBLIC_CDN_URL") val cdnUrl: String,
)

@Serializable
class HomePage(
    val lastEpisodes: LastEpisodes,
)

@Serializable
class LastEpisodes(
    private val data: List<Series>,
    private val currentPage: Int,
    private val totalPage: Int,
) {
    fun toMangasPage(baseUrl: String) = MangasPage(data.map { it.toSManga(baseUrl) }, currentPage < totalPage)
}

@Serializable
class BrowsePage(
    private val series: List<Series>,
    private val currentPage: Int,
    private val totalPages: Int,
) {
    fun toMangasPage(baseUrl: String) = MangasPage(series.map { it.toSManga(baseUrl) }, currentPage < totalPages)
}

@Serializable
class SeriesPage(
    val series: Series,
    val recommended: List<Series>,
)

@Serializable
class Series(
    private val slug: String,
    private val name: String,
    private val nameNative: String?,
    private val nameRomaji: String?,
    private val image: String?,
    private val description: String?,
    private val status: Int?,
    private val country: Int?,
    private val resolvedCategories: List<Category>?,
    private val point: Double?,
    private val totalView: Long?,
    private val releaseDate: String?,
    private val bottomInfo: String?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = "/manga/$slug",
        title = name,
        altTitles = listOfNotNull(nameNative, nameRomaji).filter { it.isNotBlank() && it != name }.distinct(),
        thumbnailUrl = image?.let { "$baseUrl/upload/".toHttpUrl().resolve(it.removePrefix("/"))!!.toString() },
        status = when (status) {
            1 -> SManga.Status.ONGOING
            2 -> SManga.Status.COMPLETED
            3 -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = when (country) {
            1 -> "zh"
            2 -> "ko"
            3 -> "ja"
            else -> null
        },
        rating = SManga.Rating.of(point, 10),
        description = MarkdownDescription.Builder().description(description).build(),
        genres = resolvedCategories.orEmpty().map { it.title },
        extraInfo = listOf(
            SManga.ExtraInfo("Çıkış Yılı", releaseDate?.take(4)),
            SManga.ExtraInfo("Bilgi", bottomInfo),
        ),
        stats = SManga.Stats(views = totalView),
    )
}

@Serializable
class Category(
    val title: String,
)

@Serializable
class EpisodeListPage(
    val series: EpisodeList,
)

@Serializable
class EpisodeList(
    private val slug: String,
    @SerialName("SeriesEpisode") private val episodes: List<Episode>,
) {
    fun toSChapterList() = episodes.map { it.toSChapter(slug) }
}

@Serializable
class Episode(
    private val order: Double,
    private val name: String?,
    private val slug: String,
    private val createdDate: String?,
) {
    fun toSChapter(seriesSlug: String): SChapter {
        val number = order.toString().removeSuffix(".0")
        return SChapter(
            url = "/manga/$seriesSlug/$slug",
            name = buildString {
                append("Bölüm ", number)
                if (!name.isNullOrBlank() && name != number) append(" - ", name)
            },
            number = order,
            dateUpload = Instant.tryParse(createdDate),
        )
    }
}

@Serializable
class EpisodePage(
    val episode: EpisodeImages,
)

@Serializable
class EpisodeImages(
    val images: List<String>,
)
