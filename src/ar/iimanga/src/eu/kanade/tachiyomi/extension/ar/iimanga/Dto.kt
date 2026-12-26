package eu.kanade.tachiyomi.extension.ar.iimanga

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseCount
import kotlinx.serialization.Serializable
import org.jsoup.nodes.Document
import kotlin.time.Instant

@Serializable
class CatalogDto(
    private val items: List<MangaDto>,
    private val hasMore: Boolean,
) {
    fun toMangasPage() = MangasPage(items.map { it.toSManga() }, hasMore)
}

@Serializable
class UpdatesDto(
    private val updates: List<UpdateDto>,
    private val hasMore: Boolean,
) {
    // One entry per chapter
    fun toMangasPage() = MangasPage(updates.map { it.manga.toSManga() }.distinctBy { it.url }, hasMore)
}

@Serializable
class UpdateDto(val manga: MangaDto)

@Serializable
class MangaDto(
    private val slug: String,
    private val title: String,
    private val poster: String?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = poster,
    )
}

@Serializable
class DetailsDto(
    private val slug: String,
    private val title: String,
    private val altNames: List<String>,
    private val artist: String,
    private val author: String,
    private val status: String,
    private val ageRating: String,
    private val ratingsCardRatingRecent: Double,
    private val ratingsCardVotesByScore: List<Int>,
    private val description: String?,
    private val genreLabels: Map<String, String>,
    private val publisher: String,
    private val chapters: List<ChapterDto>,
    val similar: List<MangaDto>,
) {
    fun toSManga(document: Document): SManga {
        val type = document.selectFirst("a[href^=/manga?type=]")!!
        val votes = ratingsCardVotesByScore.sum()
        return SManga(
            url = slug,
            title = title,
            altTitles = altNames,
            // The first one is the blurred background
            thumbnailUrl = document.select("img[fetchpriority=high]").last()?.absUrl("src"),
            artist = artist.ifEmpty { null },
            author = author.ifEmpty { null },
            status = when (status) {
                "Ongoing" -> SManga.Status.ONGOING
                "Completed" -> SManga.Status.COMPLETED
                "Hiatus" -> SManga.Status.ON_HIATUS
                "Cancelled" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = comicTypeLanguage(type.attr("href").substringAfter("=")),
            contentRating = when (ageRating) {
                "For all" -> SManga.ContentRating.Everyone
                "12+", "13+", "15+" -> SManga.ContentRating.Teen
                "16+" -> SManga.ContentRating.Mature
                else -> SManga.ContentRating.Adults
            },
            rating = SManga.Rating.of(ratingsCardRatingRecent.takeIf { votes > 0 }, max = 10, votes = votes),
            description = MarkdownDescription.Builder().description(description).build(),
            genres = listOf(type.text()) + genreLabels.values,
            extraInfo = listOf(
                SManga.ExtraInfo("سنة الإصدار", document.selectFirst("a[href^=/manga?year=]")?.text()),
                SManga.ExtraInfo("الناشر", publisher),
            ),
            stats = SManga.Stats(
                views = document.stat("المشاهدات"),
                likes = document.stat("الإعجابات"),
                followers = document.stat("المفضلة"),
            ),
        )
    }

    private fun Document.stat(label: String) = selectFirst("p:matchesOwn(^$label:)")?.text()?.substringAfter(": ")?.parseCount()

    // The site has some chapters twice
    fun toSChapters() = chapters.map { it.toSChapter(slug) }.distinctBy { it.url }
}

@Serializable
class ChapterDto(
    private val number: Double,
    private val title: String?,
    private val createdAt: Instant,
    private val likes: Long,
    private val translator: String?,
    private val team: TeamDto?,
    private val isLocked: Boolean,
    private val lockedUntil: Instant?,
) {
    fun toSChapter(slug: String): SChapter {
        val chapter = number.toString().removeSuffix(".0")
        return SChapter(
            url = "$slug/chapter/$chapter" + (team?.let { "?team=${it.slug}" } ?: ""),
            name = "الفصل $chapter" + (title?.let { ": $it" } ?: ""),
            number = number,
            scanlators = listOfNotNull(team?.name, translator).distinct(),
            dateUpload = createdAt.toEpochMilliseconds(),
            contentAccess = when {
                !isLocked -> SChapter.ContentAccess.Open
                lockedUntil != null -> SChapter.ContentAccess.Scheduled(lockedUntil)
                else -> SChapter.ContentAccess.Locked
            },
            stats = SChapter.Stats(likes = likes),
        )
    }
}

@Serializable
class TeamDto(
    val name: String,
    val slug: String,
)

@Serializable
class ReaderDto(val chapter: ReaderChapterDto)

@Serializable
class ReaderChapterDto(val pages: List<String>)
