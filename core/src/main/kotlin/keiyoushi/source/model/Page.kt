package keiyoushi.source.model

import android.net.Uri

/** A page as sources build it. See the lib's `Page` for what each member means. */
class Page(
    val index: Int,
    val url: String = "",
    var imageUrl: String? = null,
    var uri: Uri? = null,
)
