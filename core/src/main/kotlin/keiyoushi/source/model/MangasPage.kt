package keiyoushi.source.model

/**
 * A page of manga as sources build it. See the lib's `MangasPage` for what it means.
 *
 * A data class because sources destructure and copy it, as they do with the lib's class.
 */
data class MangasPage(val mangas: List<SManga>, val hasNextPage: Boolean)
