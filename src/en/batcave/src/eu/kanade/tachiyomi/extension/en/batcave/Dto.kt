package eu.kanade.tachiyomi.extension.en.batcave

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class ApiResponse<T>(
    val data: T,
)

@Serializable
class SealedBody(
    @SerialName("ct") val content: String,
)

// In the app's order
@Serializable
class HandshakeRequest(
    @SerialName("device_id") private val deviceId: String,
    @SerialName("device_pub_pem") private val deviceKey: String,
    @SerialName("ecdh_pub_pem") private val exchangeKey: String,
    @SerialName("app_version") private val appVersion: String,
    @SerialName("app_version_code") private val appVersionCode: Int,
    @SerialName("apk_sig_hash") private val appCertificate: String,
    @SerialName("device_model") private val deviceModel: String,
    @SerialName("os_version") private val osVersion: String,
    @SerialName("ts") private val timestamp: Long,
    val nonce: String,
    @SerialName("client_proof") private val proof: String,
    @SerialName("proto_bind") private val protocol: String,
    @SerialName("attestation_chain") private val attestationChain: List<String>,
    @SerialName("attest_challenge") private val attestChallenge: String,
    @SerialName("attest_mode") private val attestMode: String,
) {
    constructor(device: Device, exchangeKey: String, stamp: Stamp, attestationChain: List<String>, challenge: String) : this(
        deviceId = device.id,
        deviceKey = device.publicKey,
        exchangeKey = exchangeKey,
        appVersion = APP_VERSION,
        appVersionCode = APP_VERSION_CODE,
        appCertificate = APP_CERTIFICATE,
        deviceModel = device.model,
        osVersion = device.osVersion,
        timestamp = stamp.seconds,
        nonce = stamp.nonce,
        proof = device.sign("BC-HANDSHAKE", device.id, stamp.seconds, stamp.nonce, exchangeKey.sha256Hex()),
        protocol = "v2",
        attestationChain = attestationChain,
        attestChallenge = challenge,
        attestMode = "v2",
    )
}

@Serializable
class ChallengeRequest(
    @SerialName("device_id") private val deviceId: String,
)

@Serializable
class ChallengeResponse(
    val challenge: String,
)

@Serializable
class HandshakeResponse(
    @SerialName("session_id") val sessionId: String,
    @SerialName("server_ecdh_pem") val serverKey: String,
)

@Serializable
class CatalogRequest(
    private val page: Int,
    private val limit: Int,
    private val sort: String,
    // Like the app, unset filters are left out
    @SerialName("genres_in") private val genres: List<Int> = emptyList(),
    @SerialName("genres_ex") private val excludedGenres: List<Int> = emptyList(),
    @SerialName("publishers_in") private val publishers: List<Int> = emptyList(),
    @SerialName("publishers_ex") private val excludedPublishers: List<Int> = emptyList(),
    @SerialName("adult_in") private val ageRatings: List<Int> = emptyList(),
    @SerialName("adult_ex") private val excludedAgeRatings: List<Int> = emptyList(),
    @SerialName("types_in") private val statuses: List<String> = emptyList(),
    @SerialName("year_from") private val yearFrom: Int?,
    @SerialName("year_to") private val yearTo: Int?,
    private val writer: String?,
    private val artist: String?,
    private val publisher: String?,
)

@Serializable
class SearchRequest(
    @SerialName("q") private val query: String,
    private val page: Int,
    private val limit: Int,
)

@Serializable
class ComicRequest(
    private val id: Int,
)

@Serializable
class ReaderRequest(
    @SerialName("news_id") private val comicId: Int,
    @SerialName("chapter_id") private val chapterId: Int,
)

@Serializable
class ComicList(
    val items: List<Comic>,
    @SerialName("has_more") val hasMore: Boolean,
    // Search only sends it with a shortened or fixed list
    val limit: Int?,
)

@Serializable
class Comic(
    private val id: Int,
    private val title: String,
    private val slug: String,
    private val poster: String,
) {
    fun toSManga() = SManga(url = "/$id-$slug.html", title = title, thumbnailUrl = poster)
}

@Serializable
class ComicDetails(
    private val id: Int,
    private val title: String,
    private val slug: String,
    private val poster: String,
    private val publisher: String,
    private val year: String,
    private val type: String,
    private val adult: String,
    private val score: Double,
    private val votes: Int,
    private val views: Long,
    @SerialName("readers_total") private val followers: Long,
    private val writer: String,
    private val artist: String,
    private val genres: List<String>,
    private val characters: List<Character>,
    private val synopsis: String,
    private val similar: List<Comic>,
) {
    fun toSManga() = SManga(
        url = "/$id-$slug.html",
        title = title,
        thumbnailUrl = poster,
        author = writer.ifEmpty { null },
        artist = artist.ifEmpty { null },
        status = when (type) {
            "Ongoing" -> SManga.Status.ONGOING
            "Completed" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
        contentRating = when (adult) {
            "13+" -> SManga.ContentRating.Teen
            "18+" -> SManga.ContentRating.Adults
            else -> null
        },
        // Unrated comics have a score of 0 with 0 votes
        rating = if (votes > 0) SManga.Rating.of(score, max = 5, votes = votes) else null,
        stats = SManga.Stats(views = views, followers = followers),
        description = MarkdownDescription.Builder().description(synopsis).build(),
        genres = genres + "Comic",
        extraInfo = listOf(
            SManga.ExtraInfo("Publisher", publisher),
            SManga.ExtraInfo("Year", year),
            SManga.ExtraInfo("Characters", characters.map { it.name }),
        ),
        memo = buildJsonObject { put(SIMILAR_COMICS, similar.toJsonElement()) },
    )
}

@Serializable
class Character(
    val name: String,
)

@Serializable
class ChapterList(
    private val chapters: List<Chapter>,
) {
    fun toSChapters(comicId: Int) = chapters.map { it.toSChapter(comicId) }
}

@Serializable
class Chapter(
    private val id: Int,
    private val title: String,
    private val date: String,
) {
    fun toSChapter(comicId: Int) = SChapter(
        url = "/reader/$comicId/$id",
        name = title,
        number = ISSUE_NUMBER.find(title)?.groupValues?.get(1)?.toDouble(),
        dateUpload = DATE_FORMAT.tryParseDateTime(date),
    )
}

@Serializable
class ReaderData(
    val pages: List<String>,
    // Left out when the pages are placeholders
    @SerialName("prefetch_hint") val prefetchHint: String?,
)

@Serializable
class FilterData(
    @SerialName("genre_items") val genres: List<FilterItem>,
    @SerialName("publisher_items") val publishers: List<FilterItem>,
    @SerialName("adult_items") val ageRatings: List<FilterItem>,
)

@Serializable
class FilterItem(
    val id: Int,
    val name: String,
)

const val SIMILAR_COMICS = "similar"

private val ISSUE_NUMBER = Regex("""#(\d+(?:\.\d+)?)""")

private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT).withZone(ZoneId.of("Europe/Moscow"))
