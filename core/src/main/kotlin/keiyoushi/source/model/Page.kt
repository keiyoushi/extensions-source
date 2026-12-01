package keiyoushi.source.model

/** A page as sources build it. See the lib's `Page` for what each member means. */
class Page(
    val index: Int,
    val url: String = "",
    var imageUrl: String? = null,
    var backgroundMusicUrl: String? = null,
)
