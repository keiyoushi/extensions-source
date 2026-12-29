package eu.kanade.tachiyomi.extension.all.comicomoe

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale
import kotlin.time.Instant

@Serializable
class MangaListDto(
    val items: List<MangaDto>,
    val total: Int,
)

@Serializable
class MangaDto(
    private val id: String,
    private val title: String,
    private val coverUrl: String?,
    private val status: String,
    private val contentRating: String,
    private val format: String,
    private val year: Int?,
    private val tags: List<TagDto>,
    private val comickTags: List<String>,
    private val description: String?,
    private val altTitles: List<AltTitleDto> = emptyList(),
    private val authors: List<AuthorDto> = emptyList(),
    private val demographic: String?,
    private val links: List<LinkDto> = emptyList(),
    private val originalLanguage: String?,
    private val sourceId: String?,
    private val sourceMangaId: String?,
) {
    fun toSManga(baseUrl: String, metadata: MetadataDto? = null) = SManga(url = id, title = title).apply {
        thumbnailUrl = coverUrl?.let { coverUrl(baseUrl, it) }
        status = STATUSES[this@MangaDto.status] ?: SManga.Status.UNKNOWN
        // The site shows the metadata provider's fields when the title's own record lacks them
        val tagNames = tags.map { it.name }.ifEmpty { metadata?.genres?.map { it.name }.orEmpty() }
        val extraTags = comickTags.ifEmpty { metadata?.tags?.map { it.name }.orEmpty() }
        genres = (listOfNotNull(format, demographic ?: metadata?.demographic).map { it.replaceFirstChar(Char::uppercase) } + tagNames + extraTags)
            .distinct()
        author = authors.filter { it.role == "author" }.joinToString { it.name }.ifEmpty { null }
        artist = authors.filter { it.role == "artist" }.joinToString { it.name }.ifEmpty { null }
        val mangaDexLink = sourceMangaId?.takeIf { sourceId == "mangadex" }?.let {
            "MangaDex" to HttpUrl.Builder().scheme("https").host("mangadex.org").addPathSegment("title").addPathSegment(it).build().toString()
        }
        val metadataLinks = metadata?.links.orEmpty().map { it.label to it.url } + listOfNotNull(metadata?.url?.let { metadata.providerName to it })
        description = MarkdownDescription.Builder()
            .info(
                this@MangaDto.contentRating.replaceFirstChar(Char::uppercase),
                this@MangaDto.originalLanguage?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH) },
            )
            .description(metadata?.description?.takeIf(String::isNotBlank) ?: this@MangaDto.description)
            .build()
        originalLanguage = this@MangaDto.originalLanguage?.let { Locale.forLanguageTag(it).toLanguageTag() } ?: comicTypeLanguage(format)
        contentRating = when (this@MangaDto.contentRating) {
            "safe" -> SManga.ContentRating.Everyone
            "suggestive" -> SManga.ContentRating.Teen
            "erotica" -> SManga.ContentRating.Mature
            "pornographic" -> SManga.ContentRating.Adults
            else -> null
        }
        stats = SManga.Stats(followers = metadata?.followCount?.toLong())
        extraInfo = listOf(
            SManga.ExtraInfo("Year", year?.toString()),
            SManga.ExtraInfo("Publishers", metadata?.publishers.orEmpty()),
        )
        rating = SManga.Rating.of(metadata?.rating?.takeIf { (metadata.ratingCount ?: 0) > 0 }, max = 10, votes = metadata?.ratingCount)
        altTitles = this@MangaDto.altTitles.ifEmpty { metadata?.altTitles.orEmpty() }.map { it.title }
        // The site merges both link lists, one per host
        val allLinks = (links.map { it.label to it.url } + metadataLinks + listOfNotNull(mangaDexLink))
            .distinctBy { (_, url) -> url.toHttpUrlOrNull()?.host ?: url }
        externalLinks = allLinks.map { (label, url) -> SManga.ExternalLink(label, url) }
        // Paths: /manga/<id>, /series/<id> on MangaUpdates
        val trackerIds = allLinks.associate { (label, url) -> label to url.toHttpUrlOrNull()?.pathSegments?.getOrNull(1) }
        trackers = SManga.Trackers(
            aniList = trackerIds["AniList"],
            animePlanet = trackerIds["Anime-Planet"],
            kitsu = trackerIds["Kitsu"]?.takeIf { it.toIntOrNull() != null },
            mangaUpdates = trackerIds["MangaUpdates"]?.toLongOrNull(36)?.toString(),
            myAnimeList = trackerIds["MyAnimeList"],
        )
    }

    companion object {
        private val STATUSES = mapOf(
            "ongoing" to SManga.Status.ONGOING,
            "completed" to SManga.Status.COMPLETED,
            "hiatus" to SManga.Status.ON_HIATUS,
            "cancelled" to SManga.Status.CANCELLED,
        )

        // Covers on the site's own host come from its resizing proxy (256 px by default)
        private fun coverUrl(baseUrl: String, path: String): String {
            val base = baseUrl.toHttpUrl()
            val url = base.resolve(path)!!
            if (url.host != base.host) return url.toString()
            return url.newBuilder().setQueryParameter("size", "512").build().toString()
        }
    }
}

@Serializable
class MetadataDto(
    val providerName: String,
    val url: String?,
    val description: String?,
    val altTitles: List<AltTitleDto>,
    val genres: List<NameDto>,
    val tags: List<NameDto>,
    val demographic: String?,
    val rating: Double?,
    val ratingCount: Int?,
    val followCount: Int?,
    val publishers: List<String>,
    val links: List<LinkDto>,
)

@Serializable
class NameDto(
    val name: String,
)

@Serializable
class AuthorTitlesDto(
    val titles: List<MangaDto>,
)

@Serializable
class TagDto(
    val id: String,
    val name: String,
    val group: String,
)

@Serializable
class AltTitleDto(
    val title: String,
)

@Serializable
class AuthorDto(
    val name: String,
    val role: String,
)

@Serializable
class LinkDto(
    val label: String,
    val url: String,
)

@Serializable
class ProviderDto(
    val sourceId: String,
    val name: String,
    val readableChapterCount: Int,
)

@Serializable
class ChapterListDto(
    val items: List<ChapterDto>,
    val total: Int,
)

@Serializable
class ChapterDto(
    private val id: String,
    private val title: String?,
    private val volume: String?,
    private val number: String?,
    private val scanlationGroup: String?,
    private val publishedAt: String?,
    private val viewCount: Long?,
    private val likeCount: Long?,
) {
    fun toSChapter(provider: String) = SChapter(
        url = id,
        name = buildString {
            volume?.let { append("Vol. ", it, " ") }
            number?.let { append("Ch. ", it) }
            title?.let { if (isEmpty()) append(it) else append(" - ", it) }
            if (isEmpty()) append("Oneshot")
        }.trim(),
        volume = volume?.toIntOrNull(),
        number = number?.toDoubleOrNull() ?: Double.NaN,
        scanlators = listOfNotNull(scanlationGroup?.trim(), provider).distinct(),
        dateUpload = Instant.tryParse(publishedAt),
        stats = SChapter.Stats(views = viewCount, likes = likeCount),
    )
}

@Serializable
class ChapterInfoDto(
    val chapter: ChapterMangaDto,
)

@Serializable
class ChapterMangaDto(
    val mangaId: String,
)

@Serializable
class AccessDto(
    val token: String,
)

@Serializable
class OpenBodyDto(
    private val proxyMethod: String,
    private val readerSourceId: String?,
)

@Serializable
class DirectDto(
    val browserSources: List<BrowserSourceDto>,
)

@Serializable
class BrowserSourceDto(
    val readerSourceId: String,
    val externalChapterId: String,
)

@Serializable
class AtsuDto(
    val readChapter: AtsuChapterDto,
)

@Serializable
class AtsuChapterDto(
    val pages: List<AtsuPageDto>,
)

@Serializable
class AtsuPageDto(
    val image: String,
    val number: Int = 0,
)

@Serializable
class SessionDto(
    val sessionId: String,
    val readerSourceId: String,
    val pages: List<String>,
    val drmData: List<String?>,
)
