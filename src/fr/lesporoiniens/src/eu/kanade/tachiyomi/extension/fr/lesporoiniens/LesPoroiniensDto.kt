package eu.kanade.tachiyomi.extension.fr.lesporoiniens

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

const val MEMO_SLUG = "slug"
const val MEMO_ID = "id"

/** Libraries have the addresses of the old site: today's slugs, with hyphens for the underscores. */
private fun storedUrl(slug: String) = "/" + slug.replace('_', '-')

@Serializable
class WorksDto(
    private val items: List<WorkDto>,
    private val total: Int,
    private val page: Int,
    private val limit: Int,
) {
    fun toMangasPage() = MangasPage(items.map { it.toSManga() }, page * limit < total)
}

@Serializable
class WorkDto(
    private val slug: String,
    private val title: String,
    private val coverUrl: String?,
) {
    fun toSManga() = SManga(
        url = storedUrl(slug),
        title = title,
        thumbnailUrl = coverUrl,
        memo = buildJsonObject { put(MEMO_SLUG, slug) },
    )
}

@Serializable
class DetailsDto(
    private val slug: String,
    private val title: String,
    private val altTitles: List<String>?,
    private val coverUrl: String?,
    private val category: String,
    private val status: String,
    private val releaseDate: String?,
    private val author: String?,
    private val artist: String?,
    private val description: String?,
    private val tags: List<String>,
    private val defaultReadingMode: String?,
    private val rating: RatingDto,
    private val favorites: FavoritesDto,
) {
    fun toSManga() = SManga(
        url = storedUrl(slug),
        title = title,
        altTitles = altTitles.orEmpty(),
        thumbnailUrl = coverUrl,
        artist = artist?.trim(),
        author = author?.trim(),
        status = when (status) {
            "en_cours" -> SManga.Status.ONGOING
            "termine" -> SManga.Status.COMPLETED
            "abandonne" -> SManga.Status.DROPPED
            "en_pause" -> SManga.Status.ON_HIATUS
            "a_venir" -> SManga.Status.UPCOMING
            else -> SManga.Status.UNKNOWN
        },
        rating = SManga.Rating.of(rating.average, max = 5, votes = rating.count),
        description = MarkdownDescription.Builder()
            .description(description?.takeUnless { "Pas de synopsis" in it })
            .build(),
        genres = listOf(category.replaceFirstChar { it.uppercase() }) + tags,
        extraInfo = listOf(SManga.ExtraInfo("Parution", releaseDate?.take(4))),
        stats = SManga.Stats(followers = favorites.count),
        readingMode = if (defaultReadingMode == "webtoon") SManga.ReadingMode.LongStrip else null,
        memo = buildJsonObject { put(MEMO_SLUG, slug) },
    )
}

@Serializable
class RatingDto(
    val average: Double?,
    val count: Int,
)

@Serializable
class FavoritesDto(val count: Long)

@Serializable
class ChaptersDto(private val groups: List<VolumeDto>) {
    fun toSChapters(slug: String) = groups.flatMap { it.toSChapters(slug) }
}

@Serializable
class VolumeDto(
    private val volume: String?,
    private val chapters: List<ChapterDto>,
) {
    fun toSChapters(slug: String) = chapters.map { it.toSChapter(slug, volume) }
}

@Serializable
class ChapterDto(
    private val id: String,
    private val number: String?,
    private val label: String?,
    private val title: String,
    private val publishedAt: Instant?,
    private val locked: Boolean,
    private val vipUntil: Instant?,
    private val views: Long,
    private val teams: List<TeamDto>,
) {
    fun toSChapter(slug: String, volume: String?) = SChapter(
        url = "${storedUrl(slug)}/${number ?: id}",
        name = buildString {
            if (volume != null) append("Vol. ", volume, " ")
            append(label ?: number?.let { "Ch. $it" } ?: "Chapitre spécial")
            if (title.isNotEmpty()) append(" - ", title)
        },
        volume = volume?.toIntOrNull(),
        number = number?.toDouble(),
        scanlators = teams.map { it.name },
        dateUpload = publishedAt?.toEpochMilliseconds() ?: 0,
        contentAccess = when {
            !locked -> SChapter.ContentAccess.Open
            vipUntil != null -> SChapter.ContentAccess.Scheduled(vipUntil)
            else -> SChapter.ContentAccess.Locked
        },
        stats = SChapter.Stats(views = views),
        memo = buildJsonObject {
            put(MEMO_SLUG, slug)
            put(MEMO_ID, id)
        },
    )
}

@Serializable
class TeamDto(val name: String)

@Serializable
class PagesDto(val pages: List<String>)

@Serializable
class TagDto(val name: String)
