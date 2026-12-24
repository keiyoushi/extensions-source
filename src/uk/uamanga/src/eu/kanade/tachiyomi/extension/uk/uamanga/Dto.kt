package eu.kanade.tachiyomi.extension.uk.uamanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale
import kotlin.time.Instant

@Serializable
class CatalogResponse(
    val items: List<CatalogManga>,
    val total: Int,
)

@Serializable
class CatalogManga(
    private val slug: String,
    private val name: String,
    private val cover: String,
) {
    fun toSManga() = SManga(
        url = slug,
        title = name,
        thumbnailUrl = cover,
    )
}

@Serializable
class FullManga(
    private val slug: String,
    private val name: String,
    private val cover: String,
    @SerialName("name_en") private val nameEn: String?,
    private val aliases: List<String>?,
    private val description: String,
    private val type: String,
    private val status: String,
    @SerialName("content_rating") private val contentRating: String,
    private val year: Int,
    private val genres: List<Element>,
    private val tags: List<Element>,
    private val trackers: List<Tracker>,
) {
    fun toSManga() = SManga(
        url = slug,
        title = name,
        thumbnailUrl = cover,
        altTitles = aliases.orEmpty(),
        description = description,
        genres = buildList {
            addAll(genres.map { it.nameUk })
            addAll(tags.map { it.nameUk })
        },
        status = when (this@FullManga.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = when (type) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            "oel" -> "en"
            else -> null
        },
        contentRating = when (this@FullManga.contentRating) {
            "safe" -> SManga.ContentRating.Everyone
            "suggestive" -> SManga.ContentRating.Teen
            "erotica" -> SManga.ContentRating.Mature
            "pornographic" -> SManga.ContentRating.Adults
            else -> null
        },
        extraInfo = listOf(
            SManga.ExtraInfo("Рік випуску", year.toString()),
            SManga.ExtraInfo("Назва англійською", nameEn),
        ),
        externalLinks = this@FullManga.trackers.map {
            SManga.ExternalLink("[${String.format(Locale.ROOT, "%.1f", it.score)}] ${it.name}", it.url)
        },
        trackers = SManga.Trackers(
            aniList = getTracker("anilist"),
            animePlanet = getTracker("anime_planet"),
            hikka = getTracker("hikka"),
            kitsu = getTracker("kitsu"),
            mangaBaka = getTracker("mangabaka"),
            mangaUpdates = getTracker("mangaupdates")?.toLongOrNull(36)?.toString(),
            myAnimeList = getTracker("mal"),
        ),
    )

    fun getTracker(code: String) = trackers.firstOrNull { it.code == code }?.externalId

    @Serializable
    class Tracker(
        val code: String,
        @SerialName("external_id") val externalId: String,
        val name: String,
        val url: String,
        val score: Double,
    )

    @Serializable
    class Element(
        @SerialName("name_uk") val nameUk: String,
    )
}

@Serializable
class ChaptersResponse(
    val items: List<Chapter>,
    val pages: Int,
)

@Serializable
class Chapter(
    private val number: Double,
    private val name: String,
    @SerialName("created_at") private val createdAt: String,
    private val views: Int,
) {
    fun toSChapter(slug: String) = SChapter(
        url = this@Chapter.number.toString().removeSuffix(".0"),
        name = this@Chapter.name,
        number = this@Chapter.number,
        dateUpload = Instant.tryParse(createdAt),
        scanlators = listOf("Перекладено ШІ"),
        stats = SChapter.Stats(views = views.toLong()),
        memo = buildJsonObject { put("slug", slug) },
    )
}

@Serializable
class PagesResponse(
    val pages: List<Page>,
)

@Serializable
class Page(
    val index: Int,
    val url: String,
)

@Serializable
class CatalogData(
    val genres: List<CatalogElement>,
    val tags: List<CatalogElement>,
)

@Serializable
class CatalogElement(
    val slug: String,
    @SerialName("name_uk") val name: String,
)

@Serializable
class FiltersDto(
    val genres: List<Pair<String, String>>,
    val tags: List<Pair<String, String>>,
)
