package eu.kanade.tachiyomi.extension.ko.manakor

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import kotlin.time.Instant

@Serializable
class SiteVersion(val version: String)

@Serializable
class InertiaPage<T>(val props: T)

@Serializable
class ListProps(
    val series: SeriesPage,
    val genres: List<Genre>,
)

@Serializable
class SearchProps(val results: SeriesPage)

@Serializable
class RankingProps(private val items: List<Series>) {
    fun toMangasPage(site: HttpUrl) = MangasPage(items.map { it.toSManga(site) }, false)
}

@Serializable
class SeriesProps(
    val series: Series,
    val episodes: List<Episode>,
)

@Serializable
class EpisodeProps(val images: List<Image>)

@Serializable
class LinkProps(val series: Link?) {
    // The lists of the site have a member of the same name
    @Serializable
    class Link(val slug: String?)
}

@Serializable
class SeriesPage(
    private val data: List<Series>,
    private val currentPage: Int,
    private val lastPage: Int,
) {
    fun toMangasPage(site: HttpUrl) = MangasPage(data.map { it.toSManga(site) }, currentPage < lastPage)
}

@Serializable
class Series(
    private val slug: String,
    private val title: String,
    private val coverUrl: String?,
    private val ratingAvg: Double,
    private val ratingCount: Int,
    private val genres: List<String>,
    private val isCompleted: Boolean,
    private val description: String?,
    private val bookmarkCount: Long?,
    private val viewCount: Long?,
) {
    fun toSManga(site: HttpUrl) = SManga(
        url = slug,
        title = title,
        thumbnailUrl = coverUrl?.let { site.resolve(it)!!.toString() },
        status = if (isCompleted) SManga.Status.COMPLETED else SManga.Status.ONGOING,
        contentRating = if ("성인" in genres) SManga.ContentRating.Adults else null,
        rating = if (ratingCount > 0) SManga.Rating.of(ratingAvg, 5, ratingCount) else null,
        description = MarkdownDescription.Builder().description(description).build(),
        genres = genres,
        stats = SManga.Stats(views = viewCount, followers = bookmarkCount),
        readingMode = SManga.ReadingMode.RightToLeft,
    )
}

@Serializable
class Episode(
    private val code: String,
    private val title: String,
    private val publishedAt: String?,
) {
    fun toSChapter(seriesSlug: String) = SChapter(
        url = code,
        name = title,
        volume = VOLUME.find(title)?.groupValues?.get(1)?.toInt(),
        dateUpload = Instant.tryParse(publishedAt),
        memo = buildJsonObject { put("series", seriesSlug) },
    )

    companion object {
        private val VOLUME = Regex("""(\d+)\s*권""")
    }
}

@Serializable
class Image(val url: String)

@Serializable
class Genre(
    val id: Int,
    val name: String,
)
