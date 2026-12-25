package eu.kanade.tachiyomi.extension.zh.mkzhan

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl

/** A search without result has no [data]. */
@Serializable
class MangaListDto(private val data: DataDto?) {
    fun toMangasPage(seen: Int) = MangasPage(data?.list.orEmpty().map { it.toSManga() }, data != null && seen < data.count)

    @Serializable
    class DataDto(val list: List<MangaDto>, val count: Int)
}

@Serializable
class MangaDto(
    @SerialName("comic_id") private val id: String,
    private val title: String,
    private val cover: String,
) {
    fun toSManga() = SManga(url = id, title = title, thumbnailUrl = cover.toHttps())
}

@Serializable
class ChapterListDto(private val data: List<ChapterDto>?) {
    fun toSChapters(comicId: String) = data.orEmpty().map { it.toSChapter(comicId) }.asReversed()
}

@Serializable
class ChapterDto(
    @SerialName("chapter_id") private val id: String,
    private val title: String,
    private val cover: String,
    @SerialName("start_time") private val startTime: Long,
    private val price: Int,
) {
    fun toSChapter(comicId: String): SChapter {
        val locked = price > 0
        return SChapter(
            url = id,
            name = title,
            dateUpload = startTime * 1000,
            thumbnail = SChapter.Thumbnail("${cover.toHttps()}!cover-400", aspectRatio(cover)),
            contentAccess = if (locked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
            memo = buildJsonObject {
                put("comic", comicId)
                put("locked", locked)
            },
        )
    }

    // "….-800x450.jpg"
    private fun aspectRatio(cover: String): Double {
        val (width, height) = IMAGE_SIZE.find(cover)?.destructured ?: return 1.0
        return width.toDouble() / height.toDouble()
    }
}

/** A chapter that has become paid has no [data]. */
@Serializable
class PageListDto(private val data: DataDto?) {
    // The reader has reduced pictures, the host of the covers has the originals
    fun toPages() = data?.page.orEmpty().mapIndexed { index, page ->
        Page(index, imageUrl = "https://oss.mkzcdn.com${page.image.toHttpUrl().encodedPath.substringBefore("!")}")
    }

    @Serializable
    class DataDto(val page: List<PageDto>)

    @Serializable
    class PageDto(val image: String)
}

private fun String.toHttps() = replaceFirst("http:", "https:")

private val IMAGE_SIZE = """-(\d+)x(\d+)\.""".toRegex()
