package eu.kanade.tachiyomi.extension.ar.mangatek

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Instant

@Serializable
class ApiResponse<T>(
    val data: T,
)

@Serializable
class MangaListData(
    private val mangas: List<ListManga>,
    private val pagination: Pagination,
) {
    fun toMangasPage() = MangasPage(mangas.map { it.toSManga() }, pagination.page < pagination.totalPages)
}

@Serializable
class ListManga(
    private val title: String,
    private val slug: String,
    @SerialName("cover_image")
    private val cover: String?,
) {
    fun toSManga() = SManga.create().apply {
        url = "/manga/$slug"
        title = this@ListManga.title
        thumbnailUrl = cover
    }
}

@Serializable
class Pagination(
    val page: Int,
    val totalPages: Int,
)

@Serializable
class MangaData(
    private val title: String,
    @SerialName("alternative_titles")
    private val alternativeTitles: String?,
    @SerialName("title_ar")
    private val titleAr: String?,
    private val description: String,
    @SerialName("cover_image")
    private val cover: String,
    private val status: String,
    private val type: String?,
    @SerialName("publication_year")
    private val year: Int?,
    @SerialName("Tags")
    private val tags: List<Tag>,
    private val author: String,
    @SerialName("MangaChapters")
    val chapters: List<Chapter>,
) {

    fun toSManga(url: String) = SManga.create().apply {
        this.url = url
        title = this@MangaData.title
        altTitles = (listOfNotNull(titleAr) + alternativeTitles.orEmpty().split('|'))
            .map(String::trim)
            .filter { it.isNotEmpty() && it != this@MangaData.title }
        description = MarkdownDescription.Builder()
            .info(year?.toString(), type?.replaceFirstChar(Char::uppercaseChar))
            .description(this@MangaData.description)
            .build()
        genres = tags.map { it.name }
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        thumbnailUrl = cover
        status = when (this@MangaData.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            "dropped" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        }
        author = this@MangaData.author.takeUnless {
            it.isEmpty() || it.equals("unknown", true)
        }
    }
}

@Serializable
class Chapter(
    private val title: String?,
    @SerialName("chapter_number")
    private val chapterNumber: String,
    @SerialName("created_at")
    private val createdAt: String,
    private val isAI: Int,
) {
    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        val title = this@Chapter.title?.takeIf { it.isNotEmpty() } ?: "Chapter ${this@Chapter.chapterNumber}"
        name = if (isAI == 1) "$title (مترجم)" else title
        url = "/reader/$mangaSlug/${this@Chapter.chapterNumber}"
        dateUpload = Instant.tryParse(createdAt)
    }
}

@Serializable
class Tag(
    val name: String,
    val counter: Int = 0,
)

@Serializable
class TagsResponse(
    val data: List<Tag> = emptyList(),
)

@Serializable
class OverlayData(
    val pages: List<OverlayPage> = emptyList(),
)

@Serializable
class OverlayPage(
    @SerialName("page_number") val pageNumber: Int,
    val overlays: List<Bubble> = emptyList(),
)

@Serializable
class Bubble(
    val text: String = "",
    val x: Float = 0f,
    val y: Float = 0f,
    val w: Float = 0f,
    val h: Float = 0f,
    val angle: Float = 0f,
    val color: String? = null,
    @SerialName("stroke_color") val strokeColor: String? = null,
    @SerialName("font_size_px") val fontSizePx: Float = 16f,
    @SerialName("line_height") val lineHeight: Float = 1.2f,
    @SerialName("stroke_width_px") val strokeWidthPx: Float = 0f,
    @SerialName("font_family") val fontFamily: String = "",
    @SerialName("text_align") val textAlign: String? = null,
)

@Serializable
class ChapterProps(
    val imageUrls: List<JsonElement> = emptyList(),
    val mangaSlug: String? = null,
    val chapterRef: String? = null,
    val overlayBlob: String? = null,
    val overlayPageOffset: Int? = null,
    val textMode: String? = null,
    val chapterId: Long? = null,
    val unlockToken: String? = null,
)

@Serializable
class ReaderImage(
    val url: String,
    val isTrap: Boolean = false,
    val pending: Boolean = false,
)

// Entries are a plain url, or an object marking a pending page or an off-screen decoy
fun List<JsonElement>.toReaderImages() = map {
    if (it is JsonPrimitive) ReaderImage(it.content) else it.parseAs<ReaderImage>()
}

@Serializable
class PagesRequest(
    private val chapterId: Long,
    private val mangaSlug: String,
    private val chapterNumber: String,
    private val token: String,
    private val proof: String,
)

@Serializable
class PagesResponse(
    val data: List<JsonElement>,
)

@Serializable
class UnlockRequest(
    private val chapterId: Long,
    private val token: String,
    private val proof: String,
    private val esid: String,
    private val fpc: Fpc,
    private val nonce: String? = null,
    private val pow: String? = null,
    private val turnstileToken: String? = null,
)

@Serializable
class Fpc(
    private val v: Int,
    private val ua: String,
    private val lang: String,
    private val platform: String,
    private val cores: Int,
    private val mem: Int,
    private val touch: Int,
    private val tz: String,
    private val tzOffset: Int,
    private val screen: String,
    private val avail: String,
    private val dpr: Double,
    private val canvas: String,
    private val webgl: String,
    private val app: FpcApp,
)

@Serializable
class FpcApp(
    private val webdriver: Boolean,
    private val vendor: String,
    private val plugins: Int,
    private val pdfViewer: Boolean,
    private val chromeObj: String,
    private val androidBridge: Boolean,
    private val flutter: Boolean,
    private val reactNative: Boolean,
    private val webkitHandlers: Boolean,
    private val standalone: Boolean,
)

@Serializable
class UnlockResponse(
    val overlay: String? = null,
    val ks: String? = null,
    val key: String? = null,
    @SerialName("needs_challenge") val needsChallenge: Boolean = false,
    val nonce: String? = null,
    @SerialName("pow_bits") val powBits: Int? = null,
    @SerialName("turnstile_required") val turnstileRequired: Boolean = false,
    val denied: Boolean = false,
)

@Serializable
class Signals(
    private val ua: String,
    private val lang: String,
    private val platform: String,
    private val cores: Int,
    private val mem: Int,
    private val touch: Int,
    private val tz: String,
    private val tzOffset: Int,
    private val screen: String,
    private val avail: String,
    private val dpr: Double,
    private val canvas: String,
    private val webgl: String,
)
