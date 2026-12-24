package eu.kanade.tachiyomi.extension.zh.mojoin

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jsoup.Jsoup
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class DataDto<T>(val data: T)

@Serializable
class RankingDto(private val pop: List<MangaDto>) {
    fun toMangasPage() = MangasPage(pop.map { it.toSManga() }, false)
}

@Serializable
class MangaListDto(
    @SerialName("last_page") private val lastPage: Int,
    private val data: List<MangaDto>,
) {
    fun toMangasPage(page: Int) = MangasPage(data.map { it.toSManga() }, page < lastPage)
}

@Serializable
class MangaDto(
    private val id: Int,
    private val name: String,
    private val cover: String,
    @SerialName("small_cover") private val smallCover: String?,
) {
    // Covers weigh up to 18 MB, half of the series have a small one
    fun toSManga() = SManga(url = id.toString(), title = name, thumbnailUrl = smallCover ?: cover)
}

@Serializable
class MangaDetailsDto(
    private val name: String,
    private val cover: String,
    private val author: List<AuthorDto>,
    private val publisher: List<NameDto>,
    private val intro: String,
    @SerialName("display_update_at") private val schedule: String,
    @SerialName("is_pg") private val ageMark: Int,
    private val type: List<NameDto>,
    @SerialName("hash_tag") private val tags: List<NameDto>,
    private val read: Long,
    private val like: Long,
) {
    fun toSManga(id: String) = SManga(
        url = id,
        title = name,
        thumbnailUrl = cover,
        author = author.joinToString { it.penName },
        status = when {
            "未完結" in schedule -> SManga.Status.ONGOING
            COMPLETED.any { it in schedule } -> SManga.Status.COMPLETED
            ON_HIATUS.any { it in schedule } -> SManga.Status.ON_HIATUS
            ONGOING.any { it in schedule } -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        },
        // Shown as "15 +" and "18 +"
        contentRating = when (ageMark) {
            1 -> SManga.ContentRating.Teen
            2 -> SManga.ContentRating.Adults
            else -> null
        },
        description = MarkdownDescription.Builder().description(Jsoup.parseBodyFragment(intro).body()).build(),
        genres = (type + tags).map { it.name }.distinct(),
        extraInfo = listOf(SManga.ExtraInfo("出版", publisher.map { it.name })),
        stats = SManga.Stats(views = read, likes = like),
    )
}

@Serializable
class AuthorDto(@SerialName("penname") val penName: String)

@Serializable
class NameDto(val name: String)

@Serializable
class GenreDto(val id: Int, val name: String)

@Serializable
class ChapterListDto(private val data: List<ChapterDto>) {
    fun toSChapters(comicId: String) = data.map { it.toSChapter(comicId) }.asReversed()
}

@Serializable
class ChapterDto(
    @SerialName("customized_number") private val slug: String,
    private val name: String,
    private val cover: String,
    @SerialName("publish_at") private val publishedAt: String,
    @SerialName("is_free") private val isFree: Int,
    private val like: Long,
    @SerialName("has_music_icon") private val music: Int,
) {
    fun toSChapter(comicId: String): SChapter {
        val locked = isFree != 1
        return SChapter(
            url = slug,
            name = name.trim(),
            // Extras have a suffix, such as "007_SP2": the app reads their number off the name
            number = slug.toDoubleOrNull() ?: Double.NaN,
            dateUpload = DATE_FORMAT.tryParseDateTime(publishedAt, TAIPEI),
            thumbnail = SChapter.Thumbnail(cover),
            contentAccess = if (locked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
            stats = SChapter.Stats(likes = like),
            hasMusic = music == 1,
            memo = buildJsonObject {
                put("comic", comicId)
                put("locked", locked)
            },
        )
    }
}

@Serializable
class ChapterContentDto(private val message: String, private val data: ContentDto) {
    fun toPages(): List<Page> {
        check(message != "not_allowed_area") { "您所在的國家/地區尚不開放此部作品閱讀" }
        // The site shuffles a chapter's playlist on each request
        val track = data.playlist?.firstOrNull()
        return data.content.orEmpty().mapIndexed { index, image -> Page(index, imageUrl = "${image.url}#${image.key}", musicKey = track) }
    }

    @Serializable
    class ContentDto(
        val content: List<ImageDto>?,
        @SerialName("music_playlist") val playlist: List<String>?,
    )

    @Serializable
    class ImageDto(val url: String, val key: String)
}

private val COMPLETED = listOf("完結", "Completed", "連載終了", "かんけつ", "End of Season")
private val ON_HIATUS = listOf("休更", "暫停", "休刊")
private val ONGOING = listOf("更新", "Updated", "每週")

private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
private val TAIPEI = ZoneId.of("Asia/Taipei")
