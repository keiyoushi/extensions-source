package eu.kanade.tachiyomi.extension.zh.kaobeimanhua

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val CHINA = ZoneId.of("Asia/Shanghai")

// The API gives resized covers ("1785949380.jpg.328x422.jpg"), the original is without the suffix
private val COVER_SIZE = Regex("""\.\d+x\d+\.\w+$""")

@Serializable
class ResponseDto(
    val code: Int,
    val message: String,
    val results: JsonElement,
)

@Serializable
class ComicListDto(
    private val list: List<ComicDto>,
    private val total: Int,
    private val offset: Int,
) {
    fun toMangasPage() = MangasPage(list.map { it.toSManga() }, offset + list.size < total)
}

@Serializable
class ComicDetailsDto(
    val comic: ComicDto,
    val groups: Map<String, GroupDto>,
)

@Serializable
class ComicDto(
    private val name: String,
    @SerialName("path_word") private val pathWord: String,
    private val cover: String? = null,
    private val alias: String? = null,
    private val author: List<TagDto> = emptyList(),
    private val theme: List<TagDto> = emptyList(),
    private val females: List<TagDto> = emptyList(),
    private val males: List<TagDto> = emptyList(),
    private val brief: String? = null,
    private val status: ValueDto? = null,
    private val region: ValueDto? = null,
    private val restrict: ValueDto? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = pathWord
        title = name
        thumbnailUrl = cover
    }

    fun toSMangaDetails() = toSManga().apply {
        thumbnailUrl = cover?.replace(COVER_SIZE, "")
        author = this@ComicDto.author.joinToString { it.name }.ifEmpty { null }
        genres = (theme + females + males).map { it.name }
        originalLanguage = when (region?.display) {
            "日本" -> "ja"
            "韓國", "韩国" -> "ko"
            "中國", "中国" -> "zh"
            else -> null
        }
        status = when (this@ComicDto.status?.value) {
            0 -> SManga.Status.ONGOING
            1 -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
        description = MarkdownDescription.Builder()
            .info(region?.display, restrict?.display)
            .description(brief)
            .build()
        altTitles = alias.orEmpty().split(',').map(String::trim).filter { it.isNotEmpty() && it != name }
    }
}

@Serializable
class TagDto(
    val name: String,
)

@Serializable
class ValueDto(
    val value: Int,
    val display: String,
)

@Serializable
class GroupDto(
    @SerialName("path_word") val pathWord: String,
    val name: String,
)

@Serializable
class ChapterListDto(
    val list: List<ChapterDto>,
    val total: Int,
)

@Serializable
class ChapterDto(
    private val uuid: String,
    private val name: String,
    @SerialName("comic_path_word") private val comicPathWord: String,
    @SerialName("datetime_created") private val datetimeCreated: String? = null,
) {
    fun toSChapter(group: GroupDto) = SChapter.create().apply {
        url = "$comicPathWord/$uuid"
        name = if (group.pathWord == "default") this@ChapterDto.name else "${group.name}：${this@ChapterDto.name}"
        dateUpload = DateTimeFormatter.ISO_LOCAL_DATE.tryParseDate(datetimeCreated, CHINA)
    }
}

@Serializable
class ImageDto(
    val url: String,
)
