package eu.kanade.tachiyomi.multisrc.kairatoon

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import kotlin.time.Instant

@Serializable
class WebtoonDto(
    private val slug: String,
    private val title: String,
    @SerialName("title_en") private val titleEn: String? = null,
    @SerialName("title_aliases") private val titleAliases: List<String> = emptyList(),
    @SerialName("alternative_titles") private val alternativeTitles: List<String> = emptyList(),
    private val author: String? = null,
    private val artist: String? = null,
    private val synopsis: String? = null,
    private val genres: List<String> = emptyList(),
    private val tags: List<String> = emptyList(),
    private val status: String? = null,
    private val type: String,
    @SerialName("cover_image_path") private val coverImagePath: String? = null,
    @SerialName("hero_background_path") private val heroBackgroundPath: String? = null,
    @SerialName("adult_rating") private val adultRating: String? = null,
    @SerialName("adult_login_required") val adultLoginRequired: Boolean = false,
    @SerialName("rating_avg") private val ratingAvg: Double? = null,
    @SerialName("rating_count") private val ratingCount: Int = 0,
    private val views: Long? = null,
    @SerialName("favorite_count") private val favoriteCount: Long? = null,
    @SerialName("is_hidden") private val isHidden: Boolean = false,
) {
    // Novels are text, and the site shows hidden series to its staff only
    val isComic get() = type != "novel" && !isHidden

    fun toSManga(baseUrl: HttpUrl): SManga {
        val title = title.trim()
        return SManga(
            url = "/webtoon/$slug",
            title = title,
            altTitles = (listOfNotNull(titleEn) + alternativeTitles + titleAliases).filter { it.isNotBlank() && it != title }.distinct(),
            thumbnailUrl = coverImagePath?.let { baseUrl.resolve(it)?.toString() },
            banner = heroBackgroundPath?.takeIf(String::isNotEmpty)?.let { baseUrl.resolve(it)?.toString() },
            author = author?.takeIf(String::isNotBlank),
            artist = artist?.takeIf(String::isNotBlank),
            status = when (status) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus", "season_end" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = when (type) {
                "manhwa" -> "ko"
                "manga" -> "ja"
                "manhua" -> "zh"
                else -> null
            },
            // The site's "+18" and "mild +18"
            contentRating = when (adultRating) {
                "adult" -> SManga.ContentRating.Adults
                "mild" -> SManga.ContentRating.Mature
                else -> null
            },
            rating = SManga.Rating.of(ratingAvg?.takeIf { ratingCount > 0 }, max = 5, votes = ratingCount),
            description = MarkdownDescription.Builder().description(synopsis).build(),
            genres = (listOf(type.replaceFirstChar(Char::uppercase)) + genres + tags).distinct(),
            stats = SManga.Stats(views = views, followers = favoriteCount),
        )
    }
}

@Serializable
class CountDto(val total: Int)

@Serializable
class DetailDto(
    val webtoon: WebtoonDto,
    private val chapters: List<ChapterDto>,
    private val related: List<WebtoonDto> = emptyList(),
    @SerialName("same_author") private val sameAuthor: List<WebtoonDto> = emptyList(),
) {
    // The site lists them from the first chapter
    fun toSChapters(mangaUrl: String) = chapters.map { it.toSChapter(mangaUrl, webtoon.adultLoginRequired) }.reversed()

    fun toRelatedMangas(baseUrl: HttpUrl) = (sameAuthor + related).filter { it.isComic }.map { it.toSManga(baseUrl) }.distinctBy { it.url }
}

@Serializable
class ChapterDto(
    private val number: Double,
    private val title: String,
    @SerialName("created_at") private val createdAt: String? = null,
    @SerialName("is_premium_active") private val isPremiumActive: Boolean = false,
    @SerialName("premium_until") private val premiumUntil: String? = null,
    @SerialName("view_count") private val viewCount: Long? = null,
) {
    fun toSChapter(mangaUrl: String, loginRequired: Boolean) = SChapter(
        // The site's chapter links: /bolum-15, or /bolum-15.5
        url = "$mangaUrl/bolum-${number.toString().removeSuffix(".0")}",
        name = title,
        number = number,
        dateUpload = Instant.tryParse(createdAt),
        contentAccess = when {
            // Early access, free for all at that date
            isPremiumActive && premiumUntil != null -> SChapter.ContentAccess.Scheduled(Instant.parse(premiumUntil))
            isPremiumActive || loginRequired -> SChapter.ContentAccess.Locked
            else -> SChapter.ContentAccess.Open
        },
        stats = SChapter.Stats(views = viewCount),
    )
}

@Serializable
class ReadDto(private val pages: List<String>) {
    fun toPages(baseUrl: HttpUrl) = pages.mapIndexed { index, path -> Page(index, imageUrl = baseUrl.resolve(path)!!.toString()) }
}

@Serializable
class GenreDto(val name: String)
