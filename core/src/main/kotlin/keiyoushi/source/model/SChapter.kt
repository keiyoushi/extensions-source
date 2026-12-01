package keiyoushi.source.model

import kotlinx.serialization.json.JsonObject
import kotlin.time.Instant

/**
 * A chapter as sources build it. [KeiSource][keiyoushi.source.KeiSource] hands it to the app as the lib's
 * `SChapter`, setting each member the app has. See the lib's `SChapter` for what each member means.
 */
@Suppress("PropertyName")
class SChapter {
    var url: String = ""
    var name: String = ""
    var volume: String? = null
    var chapter_number: Float = -1f
    var number: String? = null
    var scanlator: String? = null
    var scanlators: List<String> = emptyList()
    var date_upload: Long = 0
    var language: String? = null
    var contentAccess: ContentAccess = ContentAccess.Open
    var note: String? = null
    var thumbnail: Thumbnail? = null
    var memo: JsonObject = JsonObject(emptyMap())

    sealed interface ContentAccess {
        object Open : ContentAccess
        object Unlocked : ContentAccess
        object Locked : ContentAccess
        class Scheduled(val unlockAt: Instant) : ContentAccess
    }

    class Thumbnail(val url: String?, val aspectRatio: Double = 1.0)

    companion object {
        fun create() = SChapter()
    }
}
