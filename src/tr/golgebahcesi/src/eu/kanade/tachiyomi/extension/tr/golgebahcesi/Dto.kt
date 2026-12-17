package eu.kanade.tachiyomi.extension.tr.golgebahcesi

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

@Serializable
class SeriesDto(
    val slug: String,
    val title: String,
    val alternativeTitles: List<String> = emptyList(),
    val description: String?,
    val coverImage: String?,
    val cover: String?,
    val rating: Float?,
    val ratingCount: Int?,
    val type: String?,
    val status: String?,
    val genres: List<String>,
    val author: String?,
    val artist: String?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = coverImage ?: cover,
        author = author?.ifEmpty { null },
        artist = artist?.ifEmpty { null },
        status = parseStatus(status),
        genres = buildGenre(genres, type),
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
        altTitles = alternativeTitles,
        rating = SManga.Rating.of(rating?.takeIf { ratingCount != 0 }, max = 10, votes = ratingCount),
        description = MarkdownDescription.Builder()
            .description(description)
            .build(),
    )

    private fun parseStatus(status: String?): SManga.Status = when (status) {
        "ONGOING" -> SManga.Status.ONGOING
        "COMPLETED" -> SManga.Status.COMPLETED
        "HIATUS" -> SManga.Status.ON_HIATUS
        "DROPPED" -> SManga.Status.DROPPED
        else -> SManga.Status.UNKNOWN
    }

    private fun buildGenre(genres: List<String>, type: String?) = (genres + listOfNotNull(type?.lowercase()?.replaceFirstChar { it.uppercase() }))
        .distinctBy { it.lowercase() }
}

@Serializable
class SeriesListResponse(
    val data: List<SeriesDto>,
    val pagination: PaginationDto,
)

@Serializable
class PaginationDto(
    val currentPage: Int,
    val totalPages: Int,
)

@Serializable
class ChapterDto(
    val id: String,
    val seriesSlug: String,
    val number: Float,
    val title: String,
    val slug: String,
    val pages: List<PageDto>?,
    val deliverySystem: String?,
    val isLocked: Boolean,
    val releaseDate: String?,
    val createdAt: String?,
)

@Serializable
class PageDto(
    val index: Int,
    val url: String,
)

@Serializable
class Recommended(
    val recommendations: List<SeriesDto>,
)

@Serializable
class Genre(
    val name: String,
    val slug: String,
)

@Serializable
class ManifestResponse(
    @SerialName("e") val data: String?,
    @SerialName("n") val nonce: String?,
    val challenge: Boolean = false,
    val provider: String?,
    val sitekey: String?,
    val code: String?,
    val gate: JsonElement?,
    val error: String?,
)

@Serializable
class SecureManifest(
    @SerialName("ck") val contentKey: String?,
    @SerialName("ic") val integrityCoupled: Boolean = false,
    @SerialName("ek") val serverKey: String?,
    @SerialName("wk") val wrappedKey: String?,
    @SerialName("iv") val wrapIv: String?,
    val pages: List<PageDto>,
)

@Serializable
class ChallengeRequest(
    val token: String,
    val provider: String,
)

@Serializable
class DevidNonce(
    @SerialName("n") val nonce: String,
    @SerialName("b") val bits: Int = 0,
    val off: Boolean = false,
)

@Serializable
class IdentifyRequest(
    @SerialName("n") val nonce: String,
    @SerialName("c") val proof: String,
    @SerialName("p") val signals: String,
)

@Serializable
class DeviceSignals(
    @SerialName("v") val version: Int,
    @SerialName("s") val screen: ScreenSignals,
    @SerialName("b") val browser: BrowserSignals,
    @SerialName("i") val integrity: IntegritySignals,
    @SerialName("t") val buildTime: Int,
)

@Serializable
class ScreenSignals(
    @SerialName("sw") val screenWidth: Int,
    @SerialName("sh") val screenHeight: Int,
    @SerialName("aw") val availWidth: Int,
    @SerialName("ah") val availHeight: Int,
    @SerialName("cd") val colorDepth: Int,
    @SerialName("dpr") val pixelRatio: JsonPrimitive,
    @SerialName("hc") val hardwareConcurrency: Int,
    @SerialName("dm") val deviceMemory: Int,
    @SerialName("mtp") val maxTouchPoints: Int,
    @SerialName("lg") val languages: List<String>,
    @SerialName("tz") val timeZone: String,
    @SerialName("lc") val locale: String,
    @SerialName("cal") val calendar: String,
    @SerialName("num") val numberingSystem: String,
    @SerialName("hcy") val hourCycle: String,
    @SerialName("fdw") val firstDayOfWeek: Int,
    @SerialName("nf") val numberFormat: String,
    @SerialName("df") val dateFormat: String,
    @SerialName("dt") val systemFontSize: Int,
    @SerialName("dtw") val systemFontWeight: String,
    @SerialName("mq") val mediaQueries: String,
    @SerialName("vh") val voicesHash: String,
    @SerialName("vn") val voiceCount: Int,
    @SerialName("q") val storageQuota: Double,
    @SerialName("gv") val webglVendor: String,
    @SerialName("gr") val webglRenderer: String,
    @SerialName("fo") val fonts: List<String>,
    @SerialName("pf") val platform: String,
    @SerialName("ga") val webgpuAdapter: String,
    @SerialName("gt") val webgpuFeatures: List<String>,
    @SerialName("ch") val clientHints: ClientHintSignals,
)

@Serializable
class ClientHintSignals(
    @SerialName("p") val platform: String,
    @SerialName("pv") val platformVersion: String,
    @SerialName("m") val model: String,
    @SerialName("a") val architecture: String,
    @SerialName("b") val bitness: String,
    @SerialName("mo") val mobile: Boolean,
)

@Serializable
class BrowserSignals(
    @SerialName("ua") val userAgent: String,
    @SerialName("vd") val vendor: String,
    @SerialName("cv") val canvasHash: String,
    @SerialName("wg") val webglParamsHash: String,
    @SerialName("wr") val webglRenderHash: String,
    @SerialName("gl") val webgpuHash: String,
    @SerialName("au") val audioHash: String,
    @SerialName("ma") val mathHash: String,
    @SerialName("fe") val featuresHash: String,
    @SerialName("pl") val pluginsHash: String,
    @SerialName("st") val storage: String,
    @SerialName("bn") val brave: String,
)

@Serializable
class IntegritySignals(
    @SerialName("l") val tamperedFunctions: List<String>,
    @SerialName("cn") val canvasNoise: Boolean,
    @SerialName("an") val anomaly: Boolean,
    @SerialName("w") val workerMismatches: List<String>,
    @SerialName("wd") val webdriver: Boolean,
    @SerialName("h") val headlessFlags: List<String>,
    @SerialName("p") val lowQuota: Boolean,
)
