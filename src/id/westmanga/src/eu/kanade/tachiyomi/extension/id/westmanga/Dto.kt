package eu.kanade.tachiyomi.extension.id.westmanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup

@Serializable
class Data<T>(
    val data: T,
)

@Serializable
class PaginatedData<T>(
    val data: List<T>,
    val paginator: Paginator,
)

@Serializable
class Paginator(
    @SerialName("current_page") private val current: Int,
    @SerialName("last_page") private val last: Int,
) {
    fun hasNextPage() = current < last
}

@Serializable
class BrowseManga(
    private val title: String,
    private val slug: String,
    private val cover: String? = null,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        // old urls compatibility
        url = "/manga/$slug/"
        title = this@BrowseManga.title
        thumbnailUrl = this@BrowseManga.cover?.let { baseUrl.toHttpUrl().resolve(it)?.toString() }
    }
}

@Serializable
class Manga(
    private val title: String,
    private val slug: String,
    @SerialName("alternative_name") private val alternativeName: String? = null,
    @SerialName("sinopsis") private val synopsis: String? = null,
    private val cover: String? = null,
    private val author: String? = null,
    @SerialName("country_id") private val country: String? = null,
    private val status: String? = null,
    private val color: Boolean? = null,
    private val genres: List<Genre>,
    val chapters: List<Chapter>,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        // old urls compatibility
        url = "/manga/$slug/"
        title = this@Manga.title
        thumbnailUrl = this@Manga.cover?.let { baseUrl.toHttpUrl().resolve(it)?.toString() }
        author = this@Manga.author
        status = when (this@Manga.status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        genres = buildList {
            when (this@Manga.country) {
                "JP" -> add("Manga")
                "CN" -> add("Manhua")
                "KR" -> add("Manhwa")
            }
            if (this@Manga.color == true) {
                add("Colored")
            }
            this@Manga.genres.forEach { add(it.name) }
        }
        originalLanguage = when (this@Manga.country) {
            "JP" -> "ja"
            "CN" -> "zh"
            "KR" -> "ko"
            else -> null
        }

        description = MarkdownDescription.Builder()
            .description(this@Manga.synopsis?.let { Jsoup.parseBodyFragment(it, baseUrl).body() }, keepNewlines = true)
            .build()
        altTitles = listOfNotNull(this@Manga.alternativeName)
    }
}

@Serializable
class Genre(
    val name: String,
)

@Serializable
class Chapter(
    private val slug: String,
    private val number: String,
    @SerialName("created_at") private val createdAt: Time,
) {
    fun toSChapter() = SChapter.create().apply {
        // old urls compatibility
        url = "/$slug/"
        name = "Chapter ${this@Chapter.number}"
        number = this@Chapter.number.toDoubleOrNull() ?: Double.NaN
        dateUpload = createdAt.time * 1000
    }
}

@Serializable
class Time(
    val time: Long,
)

@Serializable
class ImageList(
    val images: List<String>,
)

@Serializable
class ApiGenre(
    val id: Int,
    val name: String,
    val slug: String,
)

@Serializable
class GlobalAppStorage(
    val state: GlobalAppState,
)

@Serializable
class GlobalAppState(
    val session: GlobalAppSession,
)

@Serializable
class GlobalAppSession(
    val accsessToken: String? = null,
)

@Serializable
class VisitTokenResponse(
    val token: String,
    @SerialName("expires_at") val expiresAt: Long,
)
