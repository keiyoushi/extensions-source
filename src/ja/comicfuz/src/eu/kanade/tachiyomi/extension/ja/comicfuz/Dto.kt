package eu.kanade.tachiyomi.extension.ja.comicfuz

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class MangaListResponse(
    @ProtoNumber(1) val mangas: List<Manga>,
)

@Serializable
class SearchResponse(
    @ProtoNumber(2) val mangas: List<Manga>,
    @ProtoNumber(6) val pageCountOfMangas: Int = 0,
)

@Serializable
class Manga(
    @ProtoNumber(1) private val id: Int,
    @ProtoNumber(2) private val title: String,
    @ProtoNumber(4) private val cover: String = "",
    @ProtoNumber(14) private val description: String = "",
) {
    fun toSManga(cdnUrl: String, author: String? = null, genre: String? = null) = SManga(
        url = "/manga/$id",
        title = title,
        author = author,
        genre = genre,
        thumbnailUrl = cover.ifEmpty { null }?.let { cdnUrl + it },
        description = MarkdownDescription.Builder()
            .description(description)
            .build(),
    )
}

@Serializable
class MangaDetailsResponse(
    @ProtoNumber(2) private val manga: Manga,
    @ProtoNumber(3) val chapterGroups: List<ChapterGroup>,
    @ProtoNumber(4) private val authors: List<Author>,
    @ProtoNumber(7) private val tags: List<Name>,
) {
    fun toSManga(cdnUrl: String) = manga.toSManga(
        cdnUrl,
        author = authors.ifEmpty { null }?.joinToString { it.author.name },
        genre = tags.ifEmpty { null }?.joinToString { it.name },
    )
}

@Serializable
class Author(
    @ProtoNumber(1) val author: Name,
)

@Serializable
class Name(
    @ProtoNumber(2) val name: String,
)

@Serializable
class ChapterGroup(
    @ProtoNumber(2) val chapters: List<Chapter>,
)

@Serializable
class Chapter(
    @ProtoNumber(1) private val id: Int,
    @ProtoNumber(2) private val title: String,
    @ProtoNumber(3) private val subTitle: String = "",
    @ProtoNumber(5) private val points: Point,
    @ProtoNumber(8) private val date: String = "",
) {
    val isLocked get() = points.amount > 0

    fun toSChapter() = SChapter(
        url = "/manga/viewer/$id",
        name = buildString {
            if (isLocked) append("🔒 ")
            append(title)
            if (subTitle.isNotEmpty()) append(" ", subTitle)
        },
        dateUpload = dateFormat.tryParseDate(date, zone),
    )
}

private val dateFormat = DateTimeFormatter.ofPattern("yyyy/M/d", Locale.ROOT)
private val zone = ZoneId.of("Asia/Tokyo")

@Serializable
class Point(
    @ProtoNumber(2) val amount: Int = 0,
)

@Serializable
class WebMangaViewerResponse(
    @ProtoNumber(2) val viewerData: ViewerData,
)

@Serializable
class ViewerData(
    @ProtoNumber(2) val pages: List<ViewerPage> = emptyList(),
)

@Serializable
class ViewerPage(
    @ProtoNumber(1) val image: Image? = null,
)

@Serializable
class Image(
    @ProtoNumber(1) val imageUrl: String,
    @ProtoNumber(3) val iv: String = "",
    @ProtoNumber(4) val encryptionKey: String = "",
    @ProtoNumber(7) val isExtraPage: Boolean = false,
)
