package eu.kanade.tachiyomi.extension.ko.navercomic

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ApiMangaSearchResponse(
    private val pageInfo: PageInfo,
    private val searchList: List<Manga>,
) {
    val hasNextPage: Boolean get() = pageInfo.nextPage != 0
    fun toSMangas(mType: String): List<SManga> = searchList.map { it.toSManga(mType) }
}

@Serializable
class ApiMangaChallengeResponse(
    val pageInfo: PageInfo?,
    private val list: List<MangaChallenge>,
) {
    fun toSMangas(mType: String): List<SManga> = list.map { it.toSManga(mType) }
}

@Serializable
class ApiMangaChapterListResponse(
    val pageInfo: PageInfo,
    val titleId: Int,
    val articleList: List<MangaChapter>,
) {
    val hasNextPage: Boolean get() = pageInfo.nextPage != 0
}

@Serializable
class PageInfo(
    val nextPage: Int,
)

@Serializable
class MangaChapter(
    private val serviceDateDescription: String,
    private val subtitle: String,
    @SerialName("no") private val number: Int,
    private val bgm: Boolean,
) {
    fun toSChapter(mType: String, titleId: Int, parseDate: (String) -> Long) = SChapter(
        url = "/$mType/detail?titleId=$titleId&no=$number",
        name = subtitle,
        chapterNumber = number.toFloat(),
        dateUpload = parseDate(serviceDateDescription),
        hasMusic = bgm,
    )
}

@Serializable
class Manga(
    private val thumbnailUrl: String,
    private val titleName: String,
    private val titleId: Int,
    private val finished: Boolean = false,
    private val rest: Boolean = false,
    private val communityArtists: List<Author> = emptyList(),
    private val synopsis: String?,
) {
    fun toSManga(mType: String) = SManga(
        url = "/$mType/list?titleId=$titleId",
        title = titleName,
        thumbnailUrl = thumbnailUrl,
        author = communityArtists.takeIf { it.isNotEmpty() }?.joinToString { it.name },
        status = when {
            rest -> SManga.Status.ON_HIATUS
            finished -> SManga.Status.COMPLETED
            else -> SManga.Status.ONGOING
        },
        description = MarkdownDescription.Builder()
            .description(synopsis)
            .build(),
    )
}

@Serializable
class MangaChallenge(
    private val thumbnailUrl: String,
    private val titleName: String,
    private val titleId: Int,
) {
    fun toSManga(mType: String) = SManga(
        url = "/$mType/list?titleId=$titleId",
        title = titleName,
        thumbnailUrl = thumbnailUrl,
    )
}

@Serializable
class Author(
    val name: String,
)
