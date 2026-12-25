package eu.kanade.tachiyomi.extension.ko.jjaptoon

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.parseAs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okio.IOException

@Serializable
class SeriesListDto(
    private val rows: List<SeriesDto>,
    private val total: Int,
) {
    fun toMangasPage(page: Int) = MangasPage(rows.map { it.toSManga() }, page * PAGE_SIZE < total)

    companion object {
        private const val PAGE_SIZE = 24
    }
}

@Serializable
class SeriesPageDto(
    private val detail: SeriesDto,
    private val chapters: List<ChapterDto>,
    private val cats: List<CategoryDto>,
) {
    fun toSManga() = detail.toSManga(cats)

    fun toSChapters() = chapters.asReversed().map { it.toSChapter() }
}

@Serializable
class SeriesDto(
    private val id: Int,
    private val name: String,
    private val oriName: String?,
    private val product: String?,
    private val author: String?,
    private val intro: String?,
    private val limitFor: String?,
    private val topPic: String?,
    private val pubSt: Int?,
    // JSON in a string
    private val sorParams: String?,
    private val readTimes: Long?,
    private val favTimes: Long?,
) {
    fun toSManga(categories: List<CategoryDto> = emptyList()): SManga {
        val source = sorParams?.parseAs<OfficialDto>()
        val creators = source?.metadata?.creators.orEmpty()
        val ratings = categories.filter { it.isRating }.map { it.name }
        return SManga(
            url = id.toString(),
            title = name.trim(),
            altTitles = listOfNotNull(oriName?.trim()).filter { it != name.trim() },
            // The id renews the link, which works for an hour
            thumbnailUrl = topPic?.let { "$it#$id" },
            author = creators.filter { it.isAuthor }.joinToString { it.name }.ifEmpty { author?.replace(AUTHOR_SEPARATOR, ", ") },
            artist = creators.filter { it.isArtist }.joinToString { it.name }.ifEmpty { null },
            status = when (pubSt) {
                1 -> SManga.Status.ONGOING
                2 -> SManga.Status.ON_HIATUS
                3 -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            description = MarkdownDescription.Builder().description(intro).build(),
            genres = (ratings + categories.filter { it.isGenre }.map { it.name } + source?.metadata?.tags.orEmpty()).distinct(),
            contentRating = when {
                "19+" in ratings || "성인" in ratings -> SManga.ContentRating.Adults
                limitFor == null -> null
                limitFor.startsWith("전체") -> SManga.ContentRating.Everyone
                limitFor.startsWith("12") || limitFor.startsWith("15") -> SManga.ContentRating.Teen
                else -> SManga.ContentRating.Adults
            },
            stats = SManga.Stats(views = readTimes, followers = favTimes),
            externalLinks = listOfNotNull(source?.sourceUrl?.let { SManga.ExternalLink("공식 연재", it) }),
            extraInfo = listOf(
                SManga.ExtraInfo("출판", product),
                SManga.ExtraInfo("요일", categories.filter { it.isWeekday }.map { it.name }),
            ),
            readingMode = SManga.ReadingMode.LongStrip,
        )
    }

    companion object {
        private val AUTHOR_SEPARATOR = Regex("""\s*[/,]\s*""")
    }
}

@Serializable
class OfficialDto(
    val metadata: MetadataDto?,
    @SerialName("source_url") val sourceUrl: String?,
)

@Serializable
class MetadataDto(
    val creators: List<CreatorDto> = emptyList(),
    val tags: List<String> = emptyList(),
)

@Serializable
class CreatorDto(
    val name: String,
    private val artistTypeList: List<String> = emptyList(),
    private val role: String?,
) {
    val isArtist get() = "ARTIST_PAINTER" in artistTypeList || role == "그림"
    val isAuthor get() = "ARTIST_WRITER" in artistTypeList || "ARTIST_NOVEL_ORIGIN" in artistTypeList || role == "글" || role == "원작"
}

@Serializable
class CategoryDto(
    val name: String,
    private val pid: Int,
) {
    val isRating get() = pid == 6
    val isWeekday get() = pid == 7
    val isGenre get() = pid == 8
}

@Serializable
class ReaderPageDto(val chapter: ChapterDto)

@Serializable
class ChapterDto(
    private val toonId: Int,
    private val name: String,
    private val ord: Int,
    private val pubTime: Long?,
    private val contentDir: String,
    private val dirPre: String,
    private val dirRan: Int,
    // JSON in a string
    private val sorParams: String?,
) {
    fun toSChapter() = SChapter(
        url = ord.toString(),
        name = name,
        dateUpload = pubTime ?: 0L,
        memo = buildJsonObject { put("series", toonId) },
    )

    fun toPages(imageUrl: HttpUrl): List<Page> {
        val params = sorParams?.parseAs<ImageParamsDto>()
        return List(dirRan) { index ->
            val number = (index + 1).toString().padStart(params?.numberWidth ?: 1, '0')
            val extension = if (dirPre == "mixed") params!!.formats[index] else dirPre
            val url = imageUrl.newBuilder().addPathSegments("${contentDir.removeSuffix("/")}/$number.$extension").build()
            Page(index, imageUrl = url.toString())
        }
    }
}

@Serializable
class ImageParamsDto(
    @SerialName("image_number_width") val numberWidth: Int = 1,
    @SerialName("image_formats") val formats: List<String> = emptyList(),
)

@Serializable
class EncryptedDto(@SerialName("val") private val value: String)

@Serializable
class AnswerDto(
    private val code: Int,
    private val data: String?,
) {
    fun getOrThrow(): String = data ?: throw IOException("Error $code")
}

@Serializable
class SignedUrlsDto(val data: List<String>)
