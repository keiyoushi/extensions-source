package eu.kanade.tachiyomi.extension.all.yskcomics

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames
import org.jsoup.Jsoup
import java.util.Locale

typealias PopularDto = ResponseDto<List<MangaPopularRaw>>
typealias ComicListDto = ResponseDto<ResponseInnerDto<ComicRaw>>
typealias QuickSearchDto = ResponseDto<List<MangaSearchRaw>>
typealias DetailsDto = ResponseDto<DetailsRaw>
typealias ChapterDto = ResponseDto<ResponseInnerDto<ChapterRaw>>
typealias PageDto = ResponseDto<List<String>>

@Serializable
class ResponseDto<T>(val data: T)

@Serializable
class ResponseInnerDto<T>(
    @SerialName("data_messages") val dataMessages: List<T>,
    val meta: Metadata,
)

@Serializable
class Metadata(
    @SerialName("link_next") val linkNext: String?,
)

@Serializable
class NamedEntity(
    val name: String,
)

private fun parseRating(rate: String, rateCount: Int?): SManga.Rating? = SManga.Rating.of(rate.toDoubleOrNull()?.takeIf { it > 0.0 }, 5, rateCount?.takeIf { it > 0 })

// ---

@Serializable
class MangaPopularRaw(
    private val image: String,
    @SerialName("full_name") private val fullName: String,
    private val slug: String,
    private val rate: String,
    private val writer: NamedEntity,
    private val publisher: NamedEntity,
    private val genres: List<NamedEntity>,
    @JsonNames("descrition") private val description: String,
) {
    fun toSManga(lang: String) = SManga.create().apply {
        url = "/$lang/comic/$slug"
        title = fullName
        author = writer.name
        description = Jsoup
            .parseBodyFragment(this@MangaPopularRaw.description)
            .wholeText()
            .trim()
        rating = parseRating(rate, null)
        extraInfo = listOf(SManga.ExtraInfo("Publisher", publisher.name))
        genres = this@MangaPopularRaw.genres.map { it.name }
        status = SManga.Status.UNKNOWN
        thumbnailUrl = image
    }
}

@Serializable
class ComicRaw(
    private val image: String,
    @SerialName("full_name") private val fullName: String,
    private val slug: String,
    private val rate: String,
    @SerialName("rate_count") private val rateCount: Int,
    private val writer: String,
    private val genres: List<NamedEntity>,
) {
    fun toSManga(lang: String) = SManga.create().apply {
        url = "/$lang/comic/$slug"
        title = fullName
        author = writer
        rating = parseRating(rate, rateCount)
        genres = this@ComicRaw.genres.map { it.name }
        status = SManga.Status.UNKNOWN
        thumbnailUrl = image
    }

    // Only the address of the cover has the language: /comics/<id>/<language>/<file>
    fun isIn(lang: String) = "/$lang/" in image
}

@Serializable
class MangaSearchRaw(
    @SerialName("full_name") private val fullName: String,
    private val slug: String,
    private val image: String,
) {
    fun toSManga(lang: String) = SManga.create().apply {
        url = "/$lang/comic/$slug"
        title = fullName
        status = SManga.Status.UNKNOWN
        thumbnailUrl = image
    }
}

// ---

@Serializable
class DetailsRaw(
    @SerialName("full_name") private val fullName: String,
    private val slug: String,
    private val image: String,
    private val rate: String,
    @SerialName("rate_count") private val rateCount: Int,
    @SerialName("language_code") private val languageCode: String,
    private val writer: NamedEntity,
    private val publisher: NamedEntity,
    private val genres: List<NamedEntity>,
    private val artists: List<NamedEntity>,
    private val status: String,
    private val description: String,
    @SerialName("published_at") private val publishedAt: String,
) {
    fun toSManga(lang: String): SManga = SManga.create().apply {
        url = "/$lang/comic/$slug"
        title = fullName
        artist = artists.joinToString { it.name }
        author = writer.name
        description = buildString {
            if (lang != languageCode) {
                // The site redirects to the correct language in this case. Not possible here.
                // The user has to intentionally open an invalid URL to arrive here.
                val language = runCatching {
                    Locale(lang).getDisplayLanguage(Locale.ENGLISH)
                }.getOrDefault(lang)

                append("**Sorry, this content is not available in ", language, ".**\n\n")
            }

            val plainText = Jsoup
                .parseBodyFragment(this@DetailsRaw.description)
                .wholeText()
                .trim()
            append(plainText)
        }
        rating = parseRating(rate, rateCount)
        extraInfo = listOf(
            SManga.ExtraInfo("Publisher", publisher.name),
            SManga.ExtraInfo("Published at", publishedAt),
        )
        genres = this@DetailsRaw.genres.map { it.name }
        status = when (this@DetailsRaw.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
        thumbnailUrl = image
    }
}

// ---

@Serializable
class ChapterRaw(
    private val slug: String,
    private val rank: String,
) {
    fun toSChapter(lang: String) = SChapter.create().apply {
        url = "/$lang/chapter/$slug"
        name = "#$rank"
    }
}
