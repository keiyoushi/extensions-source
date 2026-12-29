package eu.kanade.tachiyomi.extension.th.comicgo

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.time.Instant

@Serializable
class SearchPage(
    val hits: List<SearchHit>,
    val totalPages: Int,
)

@Serializable
class SearchHit(
    val comic: Comic,
)

@Serializable
class ComicPage(
    val comic: Comic,
    val chapters: ChapterList,
    val related: List<Comic>,
)

@Serializable
class Comic(
    val slug: String,
    private val title: String,
    private val altTitles: List<String>,
    private val cover: Cover,
    private val type: String,
    private val status: String,
    private val isNsfw: Boolean,
    private val ratingAvg: Double?,
    private val ratingCount: Int,
    private val viewsTotal: Long,
    private val bookmarkCount: Long,
    private val genres: List<Taxon>,
    // Only on the series page
    private val taxa: List<Taxon>?,
    private val description: String?,
    private val author: String?,
    private val artist: String?,
    private val releaseYear: Int?,
    private val links: Map<String, String>?,
) {
    fun toSManga(): SManga {
        val taxa = taxa ?: genres
        val slugs = taxa.map { it.slug }
        val links = links.orEmpty().values.mapNotNull { it.toHttpUrlOrNull() }
        return SManga(
            url = slug,
            title = title,
            altTitles = altTitles - title,
            thumbnailUrl = cover.large,
            author = author,
            artist = artist,
            status = when (status) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus" -> SManga.Status.ON_HIATUS
                "cancelled" -> SManga.Status.CANCELLED
                "upcoming" -> SManga.Status.UPCOMING
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = if ("thai-comic" in slugs) "th" else comicTypeLanguage(type),
            contentRating = when {
                isNsfw || "adult" in slugs -> SManga.ContentRating.Adults
                "mature" in slugs -> SManga.ContentRating.Mature
                else -> null
            },
            rating = SManga.Rating.of(ratingAvg, 10, ratingCount),
            description = MarkdownDescription.Builder().description(description).build(),
            genres = listOf(COMIC_TYPES[type] ?: type) + taxa.map { it.name },
            externalLinks = links.map { SManga.ExternalLink(it.host.removePrefix("www."), it.toString()) },
            extraInfo = listOf(SManga.ExtraInfo("ปีที่เผยแพร่", releaseYear?.toString())),
            trackers = SManga.Trackers(
                // https://anilist.co/manga/<id>/<title>
                aniList = links.find { it.host == "anilist.co" }?.pathSegments?.getOrNull(1),
                // https://www.mangaupdates.com/series/<id>/<title>, base 36 or already decimal
                mangaUpdates = links.find { it.host == "www.mangaupdates.com" }?.pathSegments?.getOrNull(1)
                    ?.let { it.toLongOrNull() ?: it.toLongOrNull(36) }?.toString(),
            ),
            stats = SManga.Stats(views = viewsTotal, followers = bookmarkCount),
            readingMode = if ("webtoon" in slugs) SManga.ReadingMode.LongStrip else null,
        )
    }
}

@Serializable
class Cover(
    @SerialName("lg") val large: String,
)

@Serializable
class TaxonList(
    val items: List<Taxon>,
)

@Serializable
class Taxon(
    val kind: String,
    val slug: String,
    val name: String,
)

@Serializable
class ChapterList(
    val items: List<Chapter>,
    val totalPages: Int,
)

@Serializable
class Chapter(
    private val slug: String,
    private val number: Double,
    private val title: String?,
    private val isSelfTranslated: Boolean,
    private val publishedAt: Instant,
    private val viewsTotal: Long,
    val access: Access,
) {
    fun toSChapter(isMember: Boolean) = SChapter(
        url = slug,
        // Some titles already include the number
        name = title?.takeIf { it.startsWith("ตอนที่ ") }
            ?: listOfNotNull("ตอนที่ ${number.toString().removeSuffix(".0")}", title).joinToString(" "),
        number = number,
        scanlators = if (isSelfTranslated) listOf("แปลเอง") else emptyList(),
        dateUpload = publishedAt.toEpochMilliseconds(),
        contentAccess = access.toContentAccess(isMember),
        stats = SChapter.Stats(views = viewsTotal),
    )
}

@Serializable
class Access(
    val gated: Boolean,
    private val publicAt: Instant?,
) {
    // Chapters are open to members first, "gated" ignores the login
    fun toContentAccess(isMember: Boolean) = when {
        !gated -> SChapter.ContentAccess.Open
        isMember -> SChapter.ContentAccess.Unlocked
        publicAt != null -> SChapter.ContentAccess.Scheduled(publicAt)
        else -> SChapter.ContentAccess.Locked
    }
}

@Serializable
class ChapterPage(
    val comic: Comic,
)

@Serializable
class PageList(
    val pages: List<ImagePage>,
)

@Serializable
class ImagePage(
    val src: String,
)
