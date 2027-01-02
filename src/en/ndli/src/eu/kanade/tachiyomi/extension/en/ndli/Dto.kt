package eu.kanade.tachiyomi.extension.en.ndli

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class NdliSearchRequestDto(
    val pageToken: String?,
    val filters: Map<String, List<String>>,
    val last: String?,
    val domain: String,
    val template: String,
    val key: String,
)

@Serializable
class NdliSearchResponseDto(
    val msg: String?,
    val docs: List<String>,
    val pageToken: String?,
)

@Serializable
class NdliSessionStateDto(
    @SerialName("in")
    val loggedIn: Boolean,
)

enum class NdliResourceType(val label: String) {
    NDLI_HOSTED("NDLI Document"),
    ARCHIVE_ORG("Archive.org"),
    YOUTUBE("YouTube"),
    SWAYAM("SWAYAM"),
    SPRINGER("Springer"),
    EXTERNAL_PDF("External PDF"),
    INSTITUTIONAL_REPOSITORY("Institutional Repository"),
    UNKNOWN("External Resource"),
}

@Serializable
class CapChallenge(
    @SerialName("c") val count: Int,
    @SerialName("s") val saltSize: Int,
    @SerialName("d") val difficulty: Int,
)
