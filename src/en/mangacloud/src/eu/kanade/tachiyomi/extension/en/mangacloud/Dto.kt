package eu.kanade.tachiyomi.extension.en.mangacloud

import android.app.Application
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class Data<T>(
    val data: T,
)

@Serializable
class DataList<T>(
    val list: List<T>,
)

@Serializable
class BrowseManga(
    private val id: String,
    private val title: String,
    private val cover: Image,
) {
    fun toSManga() = SManga.create().apply {
        url = id
        title = this@BrowseManga.title
        thumbnailUrl = "$CDN_URL/$id/${cover.id}.${cover.format}"
    }
}

@Serializable
class Image(
    val id: String,
    @SerialName("f") val format: String,
)

@Serializable
class Tag(
    val id: String,
    val name: String,
    val type: String,
)

@Serializable
class Manga(
    val id: String,
    private val title: String,
    @SerialName("alt_titles")
    private val altTitles: String? = null,
    @SerialName("nat_titles")
    private val nativeTitles: String? = null,
    private val description: String? = null,
    private val status: String,
    @SerialName("start_year")
    private val startYear: Int? = null,
    @SerialName("end_year")
    private val endYear: Int? = null,
    private val type: String? = null,
    private val authors: String? = null,
    private val artists: String? = null,
    @SerialName("official_raw")
    private val officialRaw: String? = null,
    @SerialName("official_english")
    private val officialEnglish: String? = null,
    private val links: Links,
    private val tags: List<Tag>,
    val chapters: List<Chapter>,
    private val cover: Image,
) {
    fun toSManga(): SManga {
        val app = runCatching { Injekt.get<Application>().packageName }.getOrNull()
        val groupTags = listOf("eu.kanade.tachiyomi.sy", "app.komikku")
            .any { app?.startsWith(it) == true }

        return SManga.create().apply {
            url = id
            title = this@Manga.title
            artist = artists?.split("•")
                ?.joinToString(transform = String::trim)
            author = authors?.split("•")
                ?.joinToString(transform = String::trim)
            description = this@Manga.description?.trim()
            extraInfo = listOf(SManga.ExtraInfo("Year", startYear?.let { start -> listOfNotNull(start, endYear).joinToString(" - ") }))
            altTitles = this@Manga.altTitles?.split("•").orEmpty() + nativeTitles?.split("、").orEmpty()
            externalLinks = listOfNotNull(
                officialRaw?.let { SManga.ExternalLink("Official Raw", it) },
                officialEnglish?.let { SManga.ExternalLink("Official English", it) },
                links.al?.let { SManga.ExternalLink("Anilist", "https://anilist.co/manga/$it") },
                links.mal?.let { SManga.ExternalLink("MyAnimeList", "https://myanimelist.net/manga/$it") },
                links.mu?.let { SManga.ExternalLink("MangaUpdates", "https://www.mangaupdates.com/series/$it") },
                links.md?.let { SManga.ExternalLink("MangaDex", "https://mangadex.org/title/$it") },
            )
            trackers = SManga.Trackers(aniList = links.al?.toString(), myAnimeList = links.mal?.toString())
            genres = buildList {
                type?.also {
                    if (groupTags) {
                        add("Type:$it")
                    } else {
                        add(it)
                    }
                }
                tags.sortedBy { it.type }
                    .mapTo(this) { tag ->
                        if (groupTags) {
                            val group = tag.type.replaceFirstChar {
                                if (it.isLowerCase()) {
                                    it.titlecase(Locale.ROOT)
                                } else {
                                    it.toString()
                                }
                            }
                            "$group:${tag.name}"
                        } else {
                            tag.name
                        }
                    }
            }
            originalLanguage = when (type?.lowercase()) {
                "manga" -> "ja"
                "manhwa" -> "ko"
                "manhua" -> "zh"
                else -> null
            }
            status = when (this@Manga.status) {
                "Ongoing" -> SManga.Status.ONGOING
                "Completed" -> SManga.Status.COMPLETED
                "Cancelled" -> SManga.Status.CANCELLED
                "Hiatus" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            }
            thumbnailUrl = "$CDN_URL/$id/${cover.id}.${cover.format}"
            initialized = true
        }
    }
}

@Serializable
class Links(
    val al: Int? = null,
    val mal: Int? = null,
    val md: String? = null,
    val mu: String? = null,
)

@Serializable
class Chapter(
    val id: String,
    val number: Float,
    val name: String? = null,
    @SerialName("created_date")
    private val createdDate: String,
) {
    val date get() = dateFormat.tryParseDateTime(createdDate.take(19), ZoneOffset.UTC)
}

private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ENGLISH)

@Serializable
class ChapterUrl(
    val comicId: String,
    val chapterId: String,
)

@Serializable
class ChapterContent(
    val id: String,
    @SerialName("comic_id")
    val comicId: String,
    val images: List<Image>,
)
