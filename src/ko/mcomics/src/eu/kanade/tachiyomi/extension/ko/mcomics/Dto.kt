package eu.kanade.tachiyomi.extension.ko.mcomics

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class ResponseDto<T>(val data: T)

@Serializable
class AccountDto(private val adultYN: String?) {
    val isAdult get() = adultYN == "Y"
}

@Serializable
class SearchDto(@SerialName("list") val lists: List<MangaListDto>)

@Serializable
class MangaListDto(@SerialName("list") val mangas: List<MangaDto>)

@Serializable
class MangaDto(
    @SerialName("mainId") private val id: Long,
    @SerialName("menucode") private val type: String,
    private val title: String,
    @SerialName("image") private val cover: String?,
    @SerialName("adultYn") val isAdult: Boolean,
) {
    // Webtoons are 1 or 3, novels 2 or 4 and comics 5 or 6, the second one for adults
    private val isWebtoon get() = type == "1" || type == "3"
    val isNovel get() = type == "2" || type == "4"

    fun toSManga() = SManga(
        url = id.toString(),
        title = title.trim(),
        thumbnailUrl = cover,
        memo = buildJsonObject { put("type", if (isWebtoon) WEBTOON else COMIC) },
    )
}

@Serializable
class MangaDetailsDto(
    private val title: String,
    @SerialName("widthImage") private val cover: String?,
    @SerialName("verticalImage") private val smallCover: String?,
    private val writer: String?,
    private val originWriter: String?,
    private val illustrator: String?,
    private val genre: String?,
    @SerialName("tagInfo") private val tags: List<TagDto>?,
    private val info: String?,
    @SerialName("series") private val schedule: String?,
    @SerialName("isAdult") private val adult: String?,
    @SerialName("list") private val chapters: List<ChapterDto>,
    @SerialName("recommend") private val recommended: List<MangaListDto>?,
    @SerialName("authorRecommend") private val byAuthors: List<MangaListDto>?,
) {
    val isAdult get() = adult == "y"

    val recommendations get() = (recommended.orEmpty() + byAuthors.orEmpty()).flatMap { it.mangas }

    fun toSManga(manga: SManga) = SManga(
        url = manga.url,
        title = title.trim(),
        thumbnailUrl = cover ?: smallCover,
        author = listOfNotNull(writer, originWriter).distinct().joinToString(),
        artist = illustrator,
        status = when {
            schedule.isNullOrBlank() -> SManga.Status.UNKNOWN
            schedule == COMPLETED -> SManga.Status.COMPLETED
            else -> SManga.Status.ONGOING
        },
        contentRating = if (isAdult) SManga.ContentRating.Adults else null,
        description = MarkdownDescription.Builder().description(info).build(),
        genres = (listOfNotNull(genre) + tags.orEmpty().map { it.name }).distinct(),
        extraInfo = listOfNotNull(
            schedule?.takeIf { it.isNotBlank() && it != COMPLETED }?.let { SManga.ExtraInfo("연재", it) },
        ),
        readingMode = if (manga.isWebtoon) SManga.ReadingMode.LongStrip else null,
        memo = manga.memo,
    )

    fun toSChapterList(manga: SManga, isLoggedIn: Boolean) = chapters
        .mapIndexed { index, chapter -> chapter.toSChapter(manga, index + 1, isAdult, isLoggedIn) }
        .asReversed()

    companion object {
        private const val COMPLETED = "완결"
    }
}

@Serializable
class TagDto(val name: String)

@Serializable
class ChapterDto(
    @SerialName("cartoonFileInfoId") private val id: Long,
    private val title: String,
    private val subTitle: String?,
    @SerialName("mcOpenDate") private val date: String?,
    @SerialName("isFree") private val free: String,
    @SerialName("isLogin") private val login: String,
    @SerialName("isAdult") private val adult: String?,
    @SerialName("paymentYn") private val isBought: Boolean?,
    private val image: String?,
) {
    private val isFree get() = free == "y"

    fun toSChapter(manga: SManga, index: Int, isAdultManga: Boolean, isLoggedIn: Boolean): SChapter {
        val title = title.trim()
        val volume = VOLUME_REGEX.find(title)?.groupValues?.get(1)?.toInt()
        val number = CHAPTER_REGEX.find(title)?.groupValues?.get(1)
        return SChapter(
            url = id.toString(),
            name = listOfNotNull(title, subTitle?.trim()?.ifEmpty { null }).joinToString(" - "),
            volume = volume,
            number = when {
                number != null -> number.replace('-', '.').toDouble()
                volume != null || title.none { it.isDigit() } -> null
                // Seasons and side stories count from 1 again
                else -> index.toDouble()
            },
            dateUpload = DATE_FORMAT.tryParseDateTime(date, ZoneId.of("Asia/Seoul")),
            thumbnail = image?.let { SChapter.Thumbnail(it, if (manga.isWebtoon) 1.8 else 0.7) },
            contentAccess = when {
                // Some free chapters are for members only
                isFree && (isLoggedIn || login == "n") -> SChapter.ContentAccess.Open
                isBought == true -> SChapter.ContentAccess.Unlocked
                else -> SChapter.ContentAccess.Locked
            },
            memo = buildJsonObject {
                put("manga", manga.path)
                put("isPaid", !isFree && isBought != true)
                put("isAdult", isAdultManga || adult == "y")
            },
        )
    }

    companion object {
        private val VOLUME_REGEX = Regex("""^(\d+)권""")
        private val CHAPTER_REGEX = Regex("""^(\d+(?:-\d)?)[화회]""")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
    }
}

@Serializable
class PagesDto(private val list: List<PageListDto>?) {
    val images get() = list?.firstOrNull()?.images?.parseAs<List<String>>().orEmpty()
}

@Serializable
class PageListDto(@SerialName("sequent") val images: String)

@Serializable
class TagGroupsDto(val groups: List<TagGroupDto>)

@Serializable
class TagGroupDto(
    @SerialName("groupName") val name: String,
    val tags: List<TagOptionDto>,
)

@Serializable
class TagOptionDto(
    @SerialName("tagId") val id: Int,
    @SerialName("tagName") val name: String,
)

const val WEBTOON = "webtoonComic"
const val COMIC = "cartoon"

val SManga.isWebtoon get() = memo.getString("type") == WEBTOON

val SManga.path get() = "${memo.getString("type")}/$url"
