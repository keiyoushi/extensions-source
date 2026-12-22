package eu.kanade.tachiyomi.extension.zh.vomic

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
private val chinaZone = ZoneId.of("Asia/Shanghai")

@Serializable
class Result<T>(
    private val data: T?,
    private val code: Int,
    private val message: String?,
) {
    val result: T
        get() {
            if (code != 200) throw Exception(message ?: "请求失败 ($code)")
            return data!!
        }
}

@Serializable
class LoginResult(
    private val token: String?,
    private val code: Int,
    private val message: String?,
) {
    val result: String
        get() {
            if (code != 200 || token == null) throw Exception(message ?: "登录失败 ($code)")
            return token
        }
}

@Serializable
class LoginPayload(
    val identity: String,
    val password: String,
)

@Serializable
class Manga(
    private val id: Int,
    private val name: String,
    private val intro: String?,
    private val cover: String?,
    private val author: String?,
    private val process: String?,
    private val tags: String?,
    private val cat: List<Category> = emptyList(),
    private val tag: List<MangaTag> = emptyList(),
    @SerialName("likes_num") private val likes: Int = 0,
    @SerialName("view_num") private val views: Int = 0,
    @SerialName("chapter_list")
    private val chapterList: List<ChapterGroup> = emptyList(),
) {
    fun toSManga() = SManga(
        url = id.toString(),
        title = name,
        thumbnailUrl = cover,
        author = author,
        genres = buildList {
            cat.mapTo(this) { it.name }
            tag.mapTo(this) { it.name }
            tags?.split(' ')?.filter(String::isNotEmpty)?.let(::addAll)
        }.distinct(),
        status = when (process) {
            "连载中" -> SManga.Status.ONGOING
            "已完结" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder()
            .description(intro)
            .build(),
        stats = SManga.Stats(views = views.toLong(), likes = likes.toLong()),
        initialized = true,
    )

    val chapters get() = chapterList.flatMap { it.values }
}

@Serializable
class Category(
    val id: Int,
    val name: String,
)

@Serializable
class MangaTag(
    val name: String,
)

@Serializable
class ChapterGroup(
    val values: List<Chapter> = emptyList(),
)

@Serializable
class Chapter(
    private val id: Int,
    private val name: String,
    @SerialName("car_id") private val mangaId: Int,
    @SerialName("group_name") private val groupName: String?,
    @SerialName("updated_at") private val updatedAt: String?,
    @SerialName("created_at") private val createdAt: String?,
) {
    fun toSChapter() = SChapter(
        url = "$mangaId/$id",
        name = name,
        dateUpload = dateFormat.tryParseDateTime(createdAt ?: updatedAt, chinaZone),
        scanlators = listOfNotNull(groupName),
    )
}

@Serializable
class Pages(
    @SerialName("img_list")
    val images: List<Image> = emptyList(),
)

@Serializable
class Image(
    val url: String?,
)
