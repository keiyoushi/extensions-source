package eu.kanade.tachiyomi.extension.zh.yibenmanhua

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class CartoonListDto(
    @SerialName("status") val status: String,
    @SerialName("data") val data: CartoonListData,
) {
    @Serializable
    class CartoonListData(
        @SerialName("count") val count: String,
        @SerialName("list") val list: List<Cartoon>,
        @SerialName("maxPage") val maxPage: Int,
    ) {
        @Serializable
        class Cartoon(
            @SerialName("id") val id: String,
            @SerialName("vid") val vid: String,
            @SerialName("title") val title: String,
            @SerialName("pc_v_cover") val pcVCover: String,
            @SerialName("information") val information: String?,
            @SerialName("author") val author: String?,
            @SerialName("is_end") val isEnd: String,
            @SerialName("newest_chapter_number") val newestChapterNumber: String?,
        )
    }
}

@Serializable
class SearchDto(
    @SerialName("status") val status: String,
    @SerialName("data") val data: SearchData,
) {
    @Serializable
    class SearchData(
        @SerialName("count") val count: String,
        @SerialName("list") val list: List<SearchResult>,
        @SerialName("maxPage") val maxPage: String,
    ) {
        @Serializable
        class SearchResult(
            @SerialName("id") val id: String,
            @SerialName("vid") val vid: String,
            @SerialName("title") val title: String,
        )
    }
}

@Serializable
class ChapterDirDto(
    @SerialName("status") val status: String,
    @SerialName("data") val data: ChapterDirData,
) {
    @Serializable
    class ChapterDirData(
        @SerialName("is_end") val isEnd: String,
        @SerialName("count") val count: String,
        @SerialName("chapters") val chapters: List<Chapter>,
    ) {
        @Serializable
        class Chapter(
            @SerialName("chapter_id") val chapterId: String,
            @SerialName("cartoon_id") val cartoonId: String,
            @SerialName("title") val title: String,
            @SerialName("volume_title") val volumeTitle: String?,
            @SerialName("is_free") val isFree: String,
        )
    }
}

@Serializable
class ChapterPageDto(
    @SerialName("status") val status: String,
    @SerialName("data") val data: ChapterPageData,
) {
    @Serializable
    class ChapterPageData(
        @SerialName("list") val list: List<PageInfo>,
        @SerialName("title") val title: String?,
        @SerialName("count") val count: String?,
        @SerialName("is_free") val isFree: String?,
    ) {
        @Serializable
        class PageInfo(
            @SerialName("img") val img: String,
            @SerialName("width") val width: String?,
            @SerialName("height") val height: String?,
        )
    }
}
