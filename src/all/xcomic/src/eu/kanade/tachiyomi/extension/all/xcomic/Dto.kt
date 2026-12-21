package eu.kanade.tachiyomi.extension.all.xcomic

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.stringOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jsoup.parser.Parser
import java.time.Instant
import java.time.ZoneOffset

@Serializable
class XComicData<T>(
    val data: T,
)

@Serializable
class XComicPaging(
    val next: Int? = 0,
    val total: Int? = 0,
) {
    fun hasNextPage() = (next ?: 0) != 0
}

@Serializable
class DateYMD(
    @SerialName("y") private val year: Int?,
    @SerialName("m") private val month: Int?,
    @SerialName("d") private val day: Int?,
) {
    override fun toString(): String = buildString {
        if (year != null) append(year)
        if (month != null) append("-", month.toString().padStart(2, '0'))
        if (day != null) append("-", day.toString().padStart(2, '0'))
    }
}

@Serializable
class XComicStrings(
    val text: String?,
)

@Serializable
class TitleTrackingSites(
    @SerialName("anilist") val aniList: Int?,
    @SerialName("myanimelist") val myAnimeList: Int?,
    // Base 36 form of the MangaUpdates series id
    @SerialName("mangaupdates") val mangaUpdates: String?,
    val kitsu: Int?,
    @SerialName("animeplanet") val animePlanet: String?,
    val shikimori: String?,
    @SerialName("mangabaka") val mangaBaka: Int?,
)

@Serializable
class TitleBrowseData(
    @SerialName("get_title_browse_items")
    val items: List<TitleBrowseNode>?,
)

@Serializable
class TitleBrowsePagerData(
    @SerialName("get_title_browse_pager")
    val pager: XComicPaging,
)

@Serializable
class TitleBrowseNode(
    val id: String?,
    val data: TitleBrowseItem?,
) {
    fun toSManga(baseUrl: String, cleanTitle: (String) -> String): SManga? {
        val titleId = id?.takeIf { it.isNotBlank() } ?: return null
        return SManga(
            url = titleId,
            title = cleanTitle(data?.title.orEmpty()).unescapeHtml().ifBlank { titleId },
            thumbnailUrl = (data?.coverLocalUrl ?: data?.coverUrl)?.toAbsoluteUrl(baseUrl),
            memo = buildJsonObject { put(MANGA_TITLE_ID_MEMO, titleId) },
        )
    }
}

@Serializable
class TitleBrowseItem(
    val title: String?,
    // Full size; cover_url is a 250 px thumbnail
    @SerialName("cover_local_url") val coverLocalUrl: String?,
    @SerialName("cover_url") val coverUrl: String?,
)

@Serializable
class ComicProbeEnvelope(
    @SerialName("get_comicNode")
    val response: XComicData<ComicProbeData?>?,
)

@Serializable
class ComicProbeData(
    val subName: String?,
    val dbStatus: String?,
    val isPublic: Boolean?,
    val translatedLanguage: String?,
    @SerialName("chaps_normal") val chapsNormal: Int?,
    @SerialName("chapterNode_up_to") val chapterUpTo: ChapterUpToNode?,
) {
    fun isLive(): Boolean = isPublic != false && (dbStatus == null || dbStatus == "normal")
}

@Serializable
class TitleNodeEnvelope(
    @SerialName("get_title_titleNode")
    val response: XComicData<TitleNodeData?>?,
)

@Serializable
class TitleNodeData(
    val id: String?,
    val title: String?,
    @SerialName("alt_titles") val altTitles: List<String?>?,
    @SerialName("native_title") val nativeTitle: String?,
    @SerialName("romanized_title") val romanizedTitle: String?,
    @SerialName("original_language") val originalLanguage: String?,
    @SerialName("translated_languages") val translatedLanguages: List<String?>?,
    val authors: List<String>?,
    val artists: List<String>?,
    @SerialName("content_rating_id") val contentRating: String?,
    @SerialName("type_id") val typeId: String?,
    @SerialName("demographic_ids") val demographicIds: List<String>?,
    @SerialName("genre_ids") val genreIds: List<String>?,
    @SerialName("format_ids") val formatIds: List<String>?,
    val year: Int?,
    val type: String?,
    val status: String?,
    val description: String?,
    @SerialName("cover_local_url") val coverLocalUrl: String?,
    @SerialName("cover_url") val coverUrl: String?,
    @SerialName("total_chapters") val totalChapters: Int?,
    @SerialName("total_follows") val totalFollows: Int?,
    @SerialName("total_reviews") val totalReviews: Int?,
    @SerialName("total_comments") val totalComments: Int?,
    @SerialName("vote_avg") val voteAvg: Float?,
    @SerialName("vote_users") val voteUsers: Int?,
    @SerialName("vote_val") val voteVal: Float?,
    @SerialName("chap_last_public_at") val chapLastPublicAt: Long?,
    @SerialName("is_merged") val isMerged: Boolean?,
    @SerialName("merged_to") val mergedTo: String?,
    @SerialName("comic_ids") val comicIds: List<String>?,
    @SerialName("tracking_sites") val trackingSites: TitleTrackingSites?,
) {
    fun toBrowseNode() = TitleBrowseNode(
        id = id,
        data = TitleBrowseItem(title = title, coverLocalUrl = coverLocalUrl, coverUrl = coverUrl),
    )
}

@Serializable
class ComicNode(
    private val name: String,
    private val altNames: List<String>?,
    private val originalLanguage: String?,
    private val translatedLanguage: String?,
    private val originalStatus: String?,
    private val originalPubFrom: DateYMD?,
    private val originalPubTill: DateYMD?,
    private val originalPubZone: String?,
    private val uploadStatus: String?,
    private val type: String?,
    private val demographics: List<String>?,
    private val contentRating: String?,
    private val genres: List<String>?,
    private val tags: List<String>?,
    private val summary: XComicStrings?,
    private val extraInfo: XComicStrings?,
    private val readDirection: String?,
    @SerialName("is_hot") private val isHot: Boolean?,
    @SerialName("is_new") private val isNew: Boolean?,
    private val follows: Int?,
    private val reviews: Int?,
    @SerialName("comments_total") private val commentsTotal: Int?,
    @SerialName("score_val") private val scoreVal: Float?,
    @SerialName("chaps_normal") private val chapsNormal: Int?,
    private val urlCover: String?,
    @SerialName("title_titleNode") private val titleNodeWrapper: XComicData<TitleNodeData?>?,
) {
    val titleNode: TitleNodeData?
        get() = titleNodeWrapper?.data

    fun toSManga(
        url: String,
        baseUrl: String,
        cleanTitle: (String) -> String,
        work: TitleNodeData,
        uploaders: List<String>,
    ): SManga {
        val displayTitle = cleanTitle(work.title ?: name).unescapeHtml()
        val trackingSites = work.trackingSites
        return SManga(
            url = url,
            title = displayTitle,
            author = work.authors?.takeIf { it.isNotEmpty() }?.joinToString(),
            artist = work.artists?.takeIf { it.isNotEmpty() }?.joinToString(),
            genres = buildSet {
                (work.type ?: work.typeId ?: type)?.let { add(it.toTitleCase()) }
                (work.demographicIds ?: demographics)?.forEach { add(it.toTitleCase()) }
                (work.contentRating ?: contentRating)?.let { add(it.toTitleCase()) }
                (work.genreIds ?: genres)?.forEach { add(it.toTitleCase()) }
                work.formatIds?.forEach { add(it.toTitleCase()) }
            }.toList(),
            status = parseStatus(work.status ?: originalStatus ?: uploadStatus, uploadStatus),
            thumbnailUrl = (work.coverLocalUrl ?: work.coverUrl ?: urlCover)?.toAbsoluteUrl(baseUrl),
            contentRating = when ((work.contentRating ?: contentRating)?.lowercase()) {
                "safe" -> SManga.ContentRating.Everyone
                "suggestive" -> SManga.ContentRating.Teen
                "erotica" -> SManga.ContentRating.Mature
                "pornographic" -> SManga.ContentRating.Adults
                else -> null
            },
            readingMode = when (readDirection) {
                "rtl" -> SManga.ReadingMode.RightToLeft
                "ltr" -> SManga.ReadingMode.LeftToRight
                "ttb" -> SManga.ReadingMode.LongStrip
                else -> null
            },
            trackers = SManga.Trackers(
                aniList = trackingSites?.aniList?.toString(),
                kitsu = trackingSites?.kitsu?.toString(),
                mangaBaka = trackingSites?.mangaBaka?.toString(),
                mangaUpdates = trackingSites?.mangaUpdates?.toLongOrNull(36)?.toString(),
                myAnimeList = trackingSites?.myAnimeList?.toString(),
                shikimori = trackingSites?.shikimori,
                animePlanet = trackingSites?.animePlanet,
            ),
            description = description(work, displayTitle, uploaders),
        )
    }

    private fun description(work: TitleNodeData, displayTitle: String, uploaders: List<String>): String? {
        val translated = work.translatedLanguages?.filterNotNull()?.takeIf { it.isNotEmpty() }
            ?: listOfNotNull(translatedLanguage)
        val alternatives = buildList {
            work.nativeTitle?.let(::add)
            work.romanizedTitle?.let(::add)
            addAll(work.altTitles.orEmpty().filterNotNull())
            addAll(altNames.orEmpty())
        }.map { it.unescapeHtml().trim() }.filter { it != displayTitle }
        val trackingSites = work.trackingSites
        val links = listOf(
            "AniList" to trackingSites?.aniList?.let { "https://anilist.co/manga/$it" },
            "MyAnimeList" to trackingSites?.myAnimeList?.let { "https://myanimelist.net/manga/$it" },
            "MangaUpdates" to trackingSites?.mangaUpdates?.let { "https://www.mangaupdates.com/series/$it" },
            "Kitsu" to trackingSites?.kitsu?.let { "https://kitsu.app/manga/$it" },
            "Anime-Planet" to trackingSites?.animePlanet?.let { "https://www.anime-planet.com/manga/$it" },
            "Shikimori" to trackingSites?.shikimori?.let { "https://shikimori.io/mangas/$it" },
            "MangaBaka" to trackingSites?.mangaBaka?.let { "https://mangabaka.org/$it" },
        )

        return MarkdownDescription.Builder()
            .rating((work.voteVal ?: work.voteAvg ?: scoreVal)?.takeIf { it > 0 }, votes = work.voteUsers?.takeIf { it > 0 })
            .info(
                "🔥 HOT".takeIf { isHot == true },
                "✨ NEW".takeIf { isNew == true },
            )
            .field("Original", (work.originalLanguage ?: originalLanguage)?.let(::languageName))
            .field("Translated", translated.map(::languageName))
            .field("Publication", originalPubFrom?.let { "$it - ${originalPubTill ?: "Ongoing"}" })
            .field("Released", work.year?.takeIf { it > 0 && originalPubFrom == null }?.toString())
            .field("Region", originalPubZone)
            .field(
                "Read Direction",
                when (readDirection) {
                    "ttb" -> "⬇️ Top To Bottom"
                    "rtl" -> "⬅️ Right To Left"
                    "ltr" -> "➡️ Left To Right"
                    else -> readDirection
                },
            )
            .field("Updated", work.chapLastPublicAt?.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() })
            .field("Follows", (work.totalFollows ?: follows)?.takeIf { it > 0 }?.toString())
            .field("Reviews", (work.totalReviews ?: reviews)?.takeIf { it > 0 }?.toString())
            .field("Comments", (work.totalComments ?: commentsTotal)?.takeIf { it > 0 }?.toString())
            .field("Chapters", (work.totalChapters ?: chapsNormal)?.takeIf { it > 0 }?.toString())
            .separator()
            .markdown((work.description?.takeIf { it.isNotBlank() } ?: summary?.text)?.unescapeHtml()?.toMarkdownUrls())
            .separator()
            .field("Uploaders", uploaders)
            .field("Tags", tags.orEmpty())
            .links(links, label = "External Links")
            .altTitles(alternatives, label = "Alternative Titles")
            .separator()
            .markdown(extraInfo?.text?.unescapeHtml()?.toMarkdownUrls())
            .build()
    }
}

private fun languageName(code: String): String = languages.firstOrNull { it.second == code }?.first ?: code

private fun parseStatus(status: String?, uploadStatus: String?): SManga.Status {
    val lower = status?.lowercase() ?: return SManga.Status.UNKNOWN
    return when {
        "pending" in lower -> SManga.Status.UNKNOWN
        "releasing" in lower || "ongoing" in lower -> SManga.Status.ONGOING
        "cancelled" in lower -> SManga.Status.CANCELLED
        "hiatus" in lower -> SManga.Status.ON_HIATUS
        "completed" in lower -> if (uploadStatus?.lowercase()?.contains("ongoing") == true) SManga.Status.PUBLISHING_FINISHED else SManga.Status.COMPLETED
        else -> SManga.Status.UNKNOWN
    }
}

internal fun String.unescapeHtml(): String = Parser.unescapeEntities(this, false)

internal fun String.toAbsoluteUrl(baseUrl: String): String = if (startsWith("http")) this else "$baseUrl$this"

@Serializable
class ComicNodeData(
    @SerialName("get_comicNode")
    val response: XComicData<ComicNode>,
)

@Serializable
class ChapterUpToNode(
    val data: ChapterUpToData?,
)

@Serializable
class ChapterUpToData(
    val datePublic: Long?,
)

@Serializable
class ChapterListData(
    @SerialName("get_comic_chapterList_fullList")
    val response: ChapterListItems,
)

@Serializable
class ChapterListUniqData(
    @SerialName("get_comic_chapterList_uniqList")
    val response: ChapterListItems,
)

@Serializable
class ChapterListItems(
    val paging: XComicPaging,
    val items: List<ApiChapterWrapper>,
)

@Serializable
class ChapterPagesData(
    @SerialName("get_chapterNode")
    val response: XComicData<ChapterImageUrls>,
)

@Serializable
class ChapterImageUrls(
    val imageUrls: List<String>,
)

@Serializable
class ApiChapterWrapper(
    val data: ChapterData,
)

@Serializable
class ChapterData(
    private val id: String,
    private val serial: Float?,
    @SerialName("dname")
    private val displayName: String = "",
    private val title: String?,
    private val urlPath: String?,
    private val dateCreate: Long?,
    private val datePublic: Long?,
    private val dateModify: Long?,
    private val chaNum: Float?,
    private val srcName: String?,
) {
    fun toSChapter(comicId: String, editionLabel: String?): SChapter {
        val uploader = srcName.normalizeEditionLabel()?.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase() else it.toString()
        }
        val number = chaNum ?: serial
        return SChapter(
            url = id,
            name = buildString {
                val numberText = number?.toString()?.removeSuffix(".0")
                if (numberText != null && !displayName.contains(numberText)) {
                    append("Chapter ", numberText)
                }
                if (displayName.isNotEmpty()) {
                    if (isNotEmpty()) append(": ")
                    append(displayName)
                }
                if (!title.isNullOrEmpty()) {
                    if (isNotEmpty()) append(": ")
                    append(title)
                }
            },
            chapterNumber = number ?: -1f,
            scanlators = listOfNotNull(editionLabel.normalizeEditionLabel() ?: uploader),
            dateUpload = dateModify ?: dateCreate ?: datePublic ?: 0L,
            memo = buildJsonObject {
                urlPath?.let { put(CHAPTER_URL_PATH_MEMO, it) }
                put(CHAPTER_COMIC_ID_MEMO, comicId)
                uploader?.let { put(CHAPTER_UPLOADER_MEMO, it) }
            },
        )
    }
}

internal const val MANGA_TITLE_ID_MEMO = "titleId"
internal const val CHAPTER_URL_PATH_MEMO = "urlPath"
internal const val CHAPTER_COMIC_ID_MEMO = "comicId"
internal const val CHAPTER_UPLOADER_MEMO = "uploader"

internal fun SChapter.comicId(): String? = memo[CHAPTER_COMIC_ID_MEMO]?.stringOrNull

internal fun SChapter.uploader(): String? = memo[CHAPTER_UPLOADER_MEMO]?.stringOrNull

internal fun String?.normalizeEditionLabel(): String? = this
    ?.let { it.unescapeHtml().replace(labelWhitespaceRegex, " ").trim() }
    ?.takeIf { it.isNotEmpty() }

private val labelWhitespaceRegex = Regex("""\s+""")

private fun String.toTitleCase(): String = replace("_", " ").split(" ").joinToString(" ") { word ->
    word.lowercase().replaceFirstChar {
        if (it.isLowerCase()) it.titlecase() else it.toString()
    }
}

// Descriptions are Markdown with bare URLs, which the app's renderer doesn't link
private val urlRegex = Regex("""(?<![\[(])(https?://[^\s<"]+)""")

private fun String.toMarkdownUrls(): String = replace(urlRegex) { match ->
    "[${match.value}](${match.value})"
}
