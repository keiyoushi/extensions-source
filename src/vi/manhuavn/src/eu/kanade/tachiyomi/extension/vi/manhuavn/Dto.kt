package eu.kanade.tachiyomi.extension.vi.manhuavn

import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class ChapterListRequest(@SerialName("ssid") private val id: String)

@Serializable
class ChapterListDto(@SerialName("d") val html: String)

@Serializable
class SeriesDto(private val dateModified: String) {
    val updated: Long get() = Instant.tryParse(dateModified)
}
