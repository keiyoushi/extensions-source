package keiyoushi.source.model

/** A page as sources build it. See the lib's `Page` for what each member means. */
class Page(
    val index: Int,
    val url: String = "",
    var imageUrl: String? = null,
) {
    // CAPTURE PROBE: not for merging
    @Deprecated("capture probe", level = DeprecationLevel.ERROR)
    val backgroundMusicUrl: Nothing get() = error("capture probe")
}
