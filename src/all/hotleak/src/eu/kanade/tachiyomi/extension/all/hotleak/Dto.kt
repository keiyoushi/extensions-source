package eu.kanade.tachiyomi.extension.all.hotleak

import keiyoushi.source.model.SChapter
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

const val MEMO_CREATOR = "creator"
const val MEMO_KIND = "kind"
const val MEMO_IMAGE = "image"
const val MEMO_THUMB = "thumb"
const val MEMO_DEPTH = "depth"
const val MEMO_VIDEOS = "videos"

private const val KIND_PHOTO = "photo"
const val KIND_VIDEO = "video"

val SChapter.isVideoPost: Boolean
    get() = memo[MEMO_KIND]?.stringOrNull == KIND_VIDEO

private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

@Serializable
class MediaDto(
    @SerialName("get_id") val id: Long,
    private val type: Int = 0,
    @SerialName("published_date") private val publishedDate: String?,
    @SerialName("count_views") private val views: Long = 0,
    private val thumbnail: String?,
    private val player: String?,
) {
    val isVideo: Boolean get() = type == TYPE_VIDEO

    fun toSChapter(creator: String, depth: Int, includeVideos: Boolean): SChapter {
        val label = if (isVideo) "Video" else "Photo"
        return SChapter(
            url = id.toString(),
            name = publishedDate?.take(16)?.let { "$label · $it" } ?: "$label #$id",
            number = null,
            dateUpload = DATE_FORMAT.tryParseDateTime(publishedDate, ZoneOffset.UTC),
            thumbnail = thumbnail?.let { SChapter.Thumbnail(it, if (isVideo) VIDEO_ASPECT else 1.0) },
            note = if (isVideo) "Video · open in WebView to watch" else null,
            stats = SChapter.Stats(views = views.takeIf { it > 0 }),
            memo = buildJsonObject {
                put(MEMO_CREATOR, creator)
                put(MEMO_KIND, if (isVideo) KIND_VIDEO else KIND_PHOTO)
                put(MEMO_DEPTH, depth)
                put(MEMO_VIDEOS, if (includeVideos) 1 else 0)
                player?.let {
                    put(MEMO_IMAGE, it)
                    thumbnail?.let { thumb -> put(MEMO_THUMB, thumb) }
                }
            },
        )
    }

    companion object {
        private const val TYPE_VIDEO = 1
        private const val VIDEO_ASPECT = 16.0 / 9
    }
}
