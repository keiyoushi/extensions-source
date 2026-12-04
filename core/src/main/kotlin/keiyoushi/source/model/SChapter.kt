package keiyoushi.source.model

import kotlinx.serialization.json.JsonObject

/**
 * A chapter as sources build it. [KeiSource][keiyoushi.source.KeiSource] hands it to the app as the lib's
 * `SChapter`. See the lib's `SChapter` for what each member means.
 */
class SChapter {
    var url: String = ""
    var name: String = ""
    var chapterNumber: Float = -1.0f
    var scanlator: String? = null
    var dateUpload: Long = 0
    var memo: JsonObject = JsonObject(emptyMap())

    companion object {
        fun create() = SChapter()
    }
}
