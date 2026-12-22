package eu.kanade.tachiyomi.extension.all.xcomic

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ApiTitleBrowseVariables(
    val word: String = "",
    val page: Int,
    val size: Int,
    val init: Int,
    val sortby: String?,
    val where: String,
    val releaseYearMin: Int?,
    val releaseYearMax: Int?,
    val incTypes: List<String> = emptyList(),
    val incDemographics: List<String> = emptyList(),
    val incContentRatings: List<String> = emptyList(),
    val incOLangs: List<String> = emptyList(),
    val incTLangs: List<String> = emptyList(),
    val incGenres: List<String> = emptyList(),
    val excGenres: List<String> = emptyList(),
    val incGenresMode: String?,
    val excGenresMode: String?,
    val origStatus: List<String> = emptyList(),
    val chapCount: String?,
    val ignoreGlobalGenres: Boolean = false,
)

@Serializable
class ApiTitleBrowseWrapper(val select: ApiTitleBrowseVariables)

@Serializable
class ApiIdVariables(val id: String)

@Serializable
class ApiChapterListSelect(
    @SerialName("comic_id")
    val comicId: String,
    val page: Int,
    val size: Int,
)

@Serializable
class ApiChapterListWrapper(val select: ApiChapterListSelect)

val TITLE_BROWSE_QUERY = $$"""
    query get_title_browse($select: Title_Browse_Select) {
        get_title_browse_items(select: $select) {
            id
            data {
                title
                cover_local_url
                cover_url
            }
        }
    }
"""

val TITLE_BROWSE_PAGER_QUERY = $$"""
    query get_title_browse_pager($select: Title_Browse_Select) {
        get_title_browse_pager(select: $select) {
            next
            total
        }
    }
"""

val COMIC_NODE_QUERY = $$"""
    query get_comicNode($id: ID!) {
        get_comicNode(id: $id) {
            data {
                altNames
                originalLanguage
                translatedLanguage
                originalStatus
                uploadStatus
                type
                demographics
                contentRating
                genres
                tags
                follows
                reviews
                comments_total
                score_val
                is_hot
                is_new
                originalPubFrom { y m d }
                originalPubTill { y m d }
                originalPubZone
                chaps_normal
                summary {
                    text
                }
                extraInfo {
                    text
                }
                readDirection
                urlCover
                title_titleNode {
                    id
                }
            }
        }
    }
"""

val CHAPTER_LIST_QUERY = $$"""
    query get_comic_chapterList_fullList($select: Select_Comic_ChapterList) {
        get_comic_chapterList_fullList(select: $select) {
            paging {
                next
                total
            }
            items {
                data {
                    id
                    serial
                    dname
                    title
                    urlPath
                    dateCreate
                    datePublic
                    dateModify
                    chaNum
                    srcName
                }
            }
        }
    }
"""

val CHAPTER_UNIQ_LIST_QUERY = $$"""
    query get_comic_chapterList_uniqList($select: Select_Comic_ChapterList_UniqList) {
        get_comic_chapterList_uniqList(select: $select) {
            paging {
                next
                total
            }
            items {
                data {
                    id
                    serial
                    dname
                    title
                    urlPath
                    dateCreate
                    datePublic
                    dateModify
                    chaNum
                    srcName
                }
            }
        }
    }
"""

val CHAPTER_PAGES_QUERY = $$"""
    query($id: ID!) {
        get_chapterNode(id: $id) {
            data {
                imageUrls
            }
        }
    }
"""
