package keiyoushi.source.model

/** A page of manga as sources build it; see the lib's `MangasPage`. */
data class MangasPage(val mangas: List<SManga>, val hasNextPage: Boolean)
