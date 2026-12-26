package eu.kanade.tachiyomi.extension.ar.despairmanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class WorkDto(
    val id: String,
    private val slug: String?,
    @SerialName("title_ar") private val titleAr: String?,
    @SerialName("title_en") private val titleEn: String?,
    @SerialName("cover_url") private val coverUrl: String?,
    private val genres: List<String>?,
    private val synopsis: String?,
    private val status: String?,
    @SerialName("author_or_studio") private val authorOrStudio: String?,
    @SerialName("release_year") private val releaseYear: Int?,
    @SerialName("views_count") private val viewsCount: Long?,
    @SerialName("likes_count") private val likesCount: Long?,
    @SerialName("rating_avg") private val ratingAvg: Double?,
    @SerialName("rating_count") private val ratingCount: Int?,
) {
    fun toSManga(): SManga {
        val titles = listOfNotNull(titleAr, titleEn).filter { it.isNotBlank() }.distinct()
        return SManga(
            // The newest works have no slug: the site takes their id in its place
            url = slug ?: id,
            title = titles.first(),
            altTitles = titles.drop(1),
            thumbnailUrl = coverUrl,
            author = authorOrStudio?.takeIf { it.isNotBlank() },
            status = when (status) {
                "مستمر" -> SManga.Status.ONGOING
                "مكتمل" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            rating = ratingCount?.takeIf { it > 0 }?.let { SManga.Rating.of(ratingAvg, 10, it) },
            description = MarkdownDescription.Builder().description(synopsis).build(),
            genres = genres.orEmpty(),
            extraInfo = listOf(SManga.ExtraInfo("سنة الإصدار", releaseYear?.toString())),
            stats = SManga.Stats(views = viewsCount, likes = likesCount),
            memo = buildJsonObject { put(DespairManga.WORK_ID, id) },
            initialized = true,
        )
    }
}

@Serializable
class ChapterDto(
    private val id: String,
    @SerialName("chapter_number") private val chapterNumber: Double,
    private val title: String?,
    private val team: String?,
    @SerialName("is_free") private val isFree: Boolean?,
    @SerialName("created_at") private val createdAt: String?,
    @SerialName("views_count") private val viewsCount: Long?,
) {
    fun toSChapter(slug: String): SChapter {
        val number = chapterNumber.toString().removeSuffix(".0")
        return SChapter(
            url = "/series/$slug/main/ch/$number",
            name = title?.takeIf { it.isNotBlank() } ?: "الفصل $number",
            number = chapterNumber,
            scanlators = listOfNotNull(team?.takeIf { it.isNotBlank() }),
            dateUpload = Instant.tryParse(createdAt),
            contentAccess = if (isFree == false) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
            stats = SChapter.Stats(views = viewsCount),
            memo = buildJsonObject { put(DespairManga.CHAPTER_ID, id) },
        )
    }
}

@Serializable
class PagesDto(
    val pages: List<String>?,
)
