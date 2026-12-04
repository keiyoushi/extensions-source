package keiyoushi.source.model

import eu.kanade.tachiyomi.source.model.UpdateStrategy
import kotlinx.serialization.json.JsonObject

/**
 * A manga as sources build it. [KeiSource][keiyoushi.source.KeiSource] hands it to the app as the lib's `SManga`.
 * See the lib's `SManga` for what each member means.
 */
class SManga {
    var url: String = ""
    var title: String = ""
    var thumbnailUrl: String? = null
    var artist: String? = null
    var author: String? = null
    var status: Int = UNKNOWN
    var description: String? = null
    var genre: String? = null
    var updateStrategy: UpdateStrategy = UpdateStrategy.ALWAYS_UPDATE
    var memo: JsonObject = JsonObject(emptyMap())
    var initialized: Boolean = false

    companion object {
        const val UNKNOWN = 0
        const val ONGOING = 1
        const val COMPLETED = 2
        const val LICENSED = 3
        const val PUBLISHING_FINISHED = 4
        const val CANCELLED = 5
        const val ON_HIATUS = 6

        fun create() = SManga()
    }
}
