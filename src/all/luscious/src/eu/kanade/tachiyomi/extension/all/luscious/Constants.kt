package eu.kanade.tachiyomi.extension.all.luscious

const val POPULAR_DEFAULT_SORT_STATE = 0
const val LATEST_DEFAULT_SORT_STATE = 6

const val FILTER_VALUE_IGNORE = "<ignore>"

val ALBUM_LIST_REQUEST_GQL = $$"""
    query AlbumList($input: AlbumListInput!) {
        album {
            list(input: $input) {
                info {
                    page
                    has_next_page
                }
                items
            }
        }
    }
""".replace("\n", " ").replace("""\s+""".toRegex(), " ")

val albumInfoQuery = $$"""
query AlbumGet($id: ID!, $pictures: PictureListInput!) {
    album {
        get(id: $id) {
            ... on Album { ...AlbumStandard }
            ... on MutationError {
                errors {
                    code message
                 }
            }
        }
    }
    picture {
        list(input: $pictures) { info { total_items } }
    }
}
fragment AlbumStandard on Album {
    __typename id title labels description created modified like_status number_of_favorites number_of_dislikes rating moderation_status marked_for_deletion marked_for_processing number_of_pictures number_of_animated_pictures number_of_duplicates slug is_manga url download_url permissions cover { width height size url } created_by { id url name display_name user_title avatar { url size } } content { id title url } language { id title url } tags { category text url count } genres { id title slug url } audiences { id title url url } last_viewed_picture { id position url } is_featured featured_date featured_by { id url name display_name user_title avatar { url size } }
}
""".trimIndent()

val albumListRelatedQuery = $$"""
query AlbumListRelated($id: ID!) {
    album {
        list_related(id: $id) {
            more_like_this { ...AlbumInSearchList }
            items_liked_like_this { ...AlbumInSearchList }
            items_created_by_this_user { ...AlbumInSearchList }
        }
    }
}
fragment AlbumInSearchList on Album {
    title url cover { url }
}
""".trimIndent()

const val PICTURES_PER_PAGE = 50
const val PAGES_PER_REQUEST = 40
const val PICTURES_PER_PART = 1000
