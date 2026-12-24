package eu.kanade.tachiyomi.extension.tr.dxdfansub

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class SeriesPageDto(
    private val data: List<SeriesDto>,
    private val pagination: PaginationDto,
) {
    fun toMangasPage() = MangasPage(data.map { it.toSManga() }, pagination.currentPage < pagination.totalPages)
}

@Serializable
class PaginationDto(val currentPage: Int, val totalPages: Int)

@Serializable
class SeriesDto(
    private val slug: String,
    private val title: String,
    private val englishTitle: String?,
    private val alternativeTitles: List<String> = emptyList(),
    private val description: String?,
    private val coverImage: String?,
    private val bannerImage: String?,
    private val type: String,
    private val status: String?,
    private val genres: List<String> = emptyList(),
    private val author: String?,
    private val artist: String?,
    private val rating: Double?,
    private val ratingCount: Int = 0,
    private val viewCount: Long?,
    private val followerCount: Long?,
    private val isAdult: Boolean = false,
    private val isEcchi: Boolean = false,
) {
    // Signed out, the API replaces the cover of an adult series
    val needsLogin get() = isAdult && coverImage?.startsWith("/image-proxy/general/") == true

    fun toSManga() = SManga(
        url = slug,
        title = title,
        altTitles = (listOfNotNull(englishTitle) + alternativeTitles).filter { it.isNotBlank() && it != title }.distinct(),
        thumbnailUrl = absoluteUrl(coverImage),
        banner = absoluteUrl(bannerImage),
        author = author?.takeIf(String::isNotBlank),
        artist = artist?.takeIf(String::isNotBlank),
        status = when (status) {
            "ONGOING" -> SManga.Status.ONGOING
            "COMPLETED" -> SManga.Status.COMPLETED
            "HIATUS" -> SManga.Status.ON_HIATUS
            "DROPPED" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = when (type) {
            "MANHWA" -> "ko"
            "MANHUA" -> "zh"
            "MANGA" -> "ja"
            else -> null
        },
        contentRating = when {
            isAdult -> SManga.ContentRating.Adults
            isEcchi -> SManga.ContentRating.Mature
            else -> null
        },
        rating = SManga.Rating.of(rating?.takeIf { ratingCount > 0 }, max = 10, votes = ratingCount),
        description = MarkdownDescription.Builder().description(description).build(),
        genres = (listOf(type.lowercase().replaceFirstChar(Char::uppercase)) + genres).distinct(),
        stats = SManga.Stats(views = viewCount, followers = followerCount),
    )
}

@Serializable
class SimilarDto(private val recommendations: List<SimilarSeriesDto>) {
    fun toSMangas() = recommendations.map { it.toSManga() }
}

@Serializable
class SimilarSeriesDto(
    private val slug: String,
    private val title: String,
    private val cover: String?,
) {
    fun toSManga() = SManga(url = slug, title = title, thumbnailUrl = absoluteUrl(cover))
}

@Serializable
class ChapterDto(
    private val seriesSlug: String,
    private val slug: String,
    private val number: Double,
    private val title: String?,
    private val releaseDate: String?,
    private val isLocked: Boolean = false,
    private val lock: LockDto?,
) {
    fun toSChapter(needsLogin: Boolean) = SChapter(
        url = "$seriesSlug/$slug",
        name = title?.takeIf(String::isNotBlank) ?: "Bölüm ${number.toString().removeSuffix(".0")}",
        number = number,
        dateUpload = Instant.tryParse(releaseDate),
        contentAccess = when {
            isLocked && lock?.unlockAt != null -> SChapter.ContentAccess.Scheduled(Instant.parse(lock.unlockAt))
            isLocked || needsLogin -> SChapter.ContentAccess.Locked
            else -> SChapter.ContentAccess.Open
        },
    )
}

@Serializable
class LockDto(val unlockAt: String?)

@Serializable
class RefusalDto(val sitekey: String?, val provider: String?)

@Serializable
class ChallengeDto(private val token: String, private val provider: String?)

@Serializable
class ManifestDto(
    private val pages: List<PageDto> = emptyList(),
    @SerialName("ek") private val serverKey: String?,
    @SerialName("wk") private val wrappedKey: String?,
    private val iv: String?,
    @SerialName("e") private val sealed: String?,
    @SerialName("n") private val nonce: String?,
) {
    fun toPages(readerKey: ReaderKey): List<Page> {
        if (sealed != null && nonce != null) return openManifest(sealed, nonce).parseAs<ManifestDto>().toPages(readerKey)

        val key = if (serverKey != null && wrappedKey != null && iv != null) "#" + readerKey.unwrap(serverKey, wrappedKey, iv) else ""
        return pages.mapIndexed { index, page -> Page(index, imageUrl = absoluteUrl(page.url) + key) }
    }
}

@Serializable
class PageDto(val url: String)

// The API gives some addresses without its host
private fun absoluteUrl(path: String?) = path?.takeIf(String::isNotEmpty)?.let { API_URL.toHttpUrl().resolve(it)?.toString() }
