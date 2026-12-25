package eu.kanade.tachiyomi.multisrc.golgebahcesi

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import kotlin.time.Instant

// Set in the memo of the series some sites only open to signed in users
internal const val AGE_RESTRICTED = "ageRestricted"

@Serializable
class SeriesDto(
    private val slug: String,
    private val title: String,
    private val alternativeTitles: List<String> = emptyList(),
    private val englishTitle: String?,
    private val description: String?,
    private val coverImage: String?,
    private val cover: String?,
    private val bannerImage: String?,
    private val rating: Double?,
    private val ratingCount: Int?,
    private val viewCount: Long?,
    private val followerCount: Long?,
    private val type: String?,
    private val status: String?,
    private val genres: List<String>,
    private val author: String?,
    private val artist: String?,
    private val isAdult: Boolean = false,
    private val isEcchi: Boolean = false,
) {
    fun toSManga(apiUrl: HttpUrl) = SManga(
        url = slug,
        title = title,
        altTitles = listOfNotNull(englishTitle) + alternativeTitles,
        thumbnailUrl = apiUrl.absolute(coverImage ?: cover),
        banner = apiUrl.absolute(bannerImage),
        author = author?.ifEmpty { null },
        artist = artist?.ifEmpty { null },
        status = parseStatus(status),
        originalLanguage = when (type) {
            "MANHWA" -> "ko"
            "MANHUA" -> "zh"
            "MANGA" -> "ja"
            else -> null
        },
        contentRating = when {
            isAdult -> SManga.ContentRating.Adults
            isEcchi -> SManga.ContentRating.Mature
            else -> null
        },
        rating = SManga.Rating.of(rating?.takeIf { ratingCount != 0 }, max = 10, votes = ratingCount),
        description = MarkdownDescription.Builder().description(description).build(),
        genres = buildGenre(genres, type),
        stats = SManga.Stats(views = viewCount, followers = followerCount),
        memo = buildJsonObject { if (isAdult || isEcchi) put(AGE_RESTRICTED, true) },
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

    // Some addresses come without the host
    private fun HttpUrl.absolute(path: String?) = path?.takeIf { it.isNotEmpty() }?.let { resolve(it)?.toString() }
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
    private val number: Double,
    private val title: String,
    val slug: String,
    val pages: List<PageDto>?,
    val deliverySystem: String?,
    private val isLocked: Boolean,
    private val lock: LockDto?,
    val adultLoginRequired: Boolean = false,
    private val releaseDate: String?,
    private val createdAt: String?,
) {
    fun toSChapter(needsLogin: Boolean) = SChapter(
        url = "/$id/$seriesSlug/$slug",
        name = title,
        number = number,
        dateUpload = Instant.tryParse(releaseDate ?: createdAt),
        contentAccess = when {
            isLocked && lock?.unlockAt != null -> SChapter.ContentAccess.Scheduled(Instant.parse(lock.unlockAt))
            isLocked || needsLogin -> SChapter.ContentAccess.Locked
            else -> SChapter.ContentAccess.Open
        },
        note = lock?.freeAfter?.let { if (it == 1) "Sonraki bölümde ücretsiz" else "$it bölüm sonra ücretsiz" },
    )
}

@Serializable
class LockDto(
    val unlockAt: String?,
    val freeAfter: Int?,
)

@Serializable
class PageDto(
    val url: String,
)

@Serializable
class Recommended(
    val recommendations: List<SeriesDto>,
)

@Serializable
class Genre(
    val name: String,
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
    @SerialName("n") val nonce: String?,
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
