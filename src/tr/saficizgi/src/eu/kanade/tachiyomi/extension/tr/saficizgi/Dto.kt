package eu.kanade.tachiyomi.extension.tr.saficizgi

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class MangaListDto(
    private val items: List<MangaDto>,
    private val page: Int,
    private val totalPages: Int,
) {
    fun toMangasPage(baseUrl: String) = MangasPage(items.map { it.toSManga(baseUrl) }, page < totalPages)
}

@Serializable
class RelatedDto(@SerialName("similarManga") private val mangas: List<MangaDto>) {
    fun toSMangas(baseUrl: String) = mangas.map { it.toSManga(baseUrl) }
}

@Serializable
class ChapterListDto(
    private val slug: String,
    private val chapters: List<ChapterDto>,
) {
    fun toSChapters(teamName: String?) = chapters.map { it.toSChapter(slug, teamName) }

    fun toPages(baseUrl: String, id: String) = chapters.first { it.id == id }.toPages(baseUrl)
}

@Serializable
class MangaDto(
    private val collectionId: String,
    private val id: String,
    private val slug: String,
    @SerialName("title_turkish") private val turkishTitle: String,
    @SerialName("title_romaji") private val romajiTitle: String,
    @SerialName("title_english") private val englishTitle: String,
    private val description: String,
    private val genres: List<String>?,
    private val status: String,
    private val cover: String,
    @SerialName("cover_url") private val coverUrl: String,
    private val banner: String,
    @SerialName("banner_url") private val bannerUrl: String,
    @SerialName("release_year") private val releaseYear: Int,
    @SerialName("is_machine") private val isMachine: Boolean,
    @SerialName("anilist_id") private val aniListId: Int,
    private val metadata: MetadataDto?,
) {
    val teamName get() = metadata?.teamName

    fun toSManga(baseUrl: String): SManga {
        // The site gives some series the AniList data of another one
        val aniList = metadata?.takeIf { it.title.romaji.orEmpty().startsWith(romajiTitle) }
        val titles = listOfNotNull(turkishTitle, romajiTitle, englishTitle, aniList?.title?.native).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return SManga(
            url = slug,
            title = titles.first(),
            altTitles = titles.drop(1),
            thumbnailUrl = getFileUrl(baseUrl, cover, coverUrl),
            banner = getFileUrl(baseUrl, banner, bannerUrl),
            author = aniList?.authors,
            artist = aniList?.artists,
            status = when (status) {
                "RELEASING" -> SManga.Status.ONGOING
                "FINISHED" -> SManga.Status.COMPLETED
                "HIATUS" -> SManga.Status.ON_HIATUS
                "CANCELLED" -> SManga.Status.CANCELLED
                "NOT_YET_RELEASED" -> SManga.Status.UPCOMING
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = aniList?.language,
            rating = SManga.Rating.of(aniList?.averageScore, 100),
            description = MarkdownDescription.Builder().description(description).build(),
            genres = genres.orEmpty(),
            externalLinks = listOfNotNull(teamName?.let { SManga.ExternalLink(it, metadata?.teamDiscord) }),
            extraInfo = listOf(
                SManga.ExtraInfo("Yıl", releaseYear.takeIf { it > 0 }?.toString()),
                SManga.ExtraInfo("Çeviri", if (isMachine) "Makine" else "İnsan"),
            ),
            trackers = SManga.Trackers(aniList = aniList?.let { aniListId.toString() }),
            readingMode = when (aniList?.language) {
                null -> null
                "ja" -> SManga.ReadingMode.RightToLeft
                else -> SManga.ReadingMode.LongStrip
            },
        )
    }

    private fun getFileUrl(baseUrl: String, file: String, url: String): String? = when {
        file.isNotEmpty() -> "$baseUrl/api/pb/api/files/$collectionId/$id/$file"
        url.isNotEmpty() -> baseUrl.toHttpUrl().resolve(url.replace("https://api.saficizgi.com", "/api/pb"))?.toString()
        else -> null
    }
}

@Serializable
class MetadataDto(
    val title: TitleDto,
    val averageScore: Int?,
    private val countryOfOrigin: String?,
    private val staff: StaffDto?,
    @SerialName("team_name") val teamName: String?,
    @SerialName("team_discord") val teamDiscord: String?,
) {
    val language get() = when (countryOfOrigin) {
        "JP" -> "ja"
        "KR" -> "ko"
        "CN" -> "zh-Hans"
        "TW" -> "zh-Hant"
        else -> null
    }

    val authors get() = staff?.getNames("Story")
    val artists get() = staff?.getNames("Art")
}

@Serializable
class TitleDto(
    val romaji: String?,
    val native: String?,
)

@Serializable
class StaffDto(private val edges: List<StaffEdgeDto>) {
    // The roles read "Original Story", "Story & Art"...
    fun getNames(role: String) = edges.filter { role in it.role.split(' ') }.map { it.node.name.full }.distinct().joinToString().ifEmpty { null }
}

@Serializable
class StaffEdgeDto(
    val role: String,
    val node: StaffNodeDto,
)

@Serializable
class StaffNodeDto(val name: StaffNameDto)

@Serializable
class StaffNameDto(val full: String)

@Serializable
class ChapterDto(
    private val collectionId: String,
    val id: String,
    private val number: Double,
    private val title: String,
    private val created: String,
    private val pages: List<String>?,
    @SerialName("pages_machine") private val machinePages: List<String>?,
) {
    fun toSChapter(slug: String, teamName: String?): SChapter {
        val numberText = number.toString().removeSuffix(".0")
        return SChapter(
            url = id,
            name = title.ifBlank { "Bölüm $numberText" },
            number = number,
            scanlators = listOfNotNull(teamName),
            dateUpload = Instant.tryParse(created.replace(' ', 'T')),
            memo = buildJsonObject {
                put("slug", slug)
                put("number", numberText)
            },
        )
    }

    fun toPages(baseUrl: String): List<Page> {
        if (!pages.isNullOrEmpty()) {
            return pages.mapIndexed { index, file -> Page(index, imageUrl = "$baseUrl/api/pb/api/files/$collectionId/$id/$file") }
        }
        // The site numbers the pages by their names as text, where 100.webp comes before 10.webp
        return machinePages.orEmpty().withIndex()
            .sortedBy { it.value.substringBefore('.').toIntOrNull() }
            .mapIndexed { index, file -> Page(index, imageUrl = getMachinePageUrl(baseUrl, id, file.index)) }
    }
}

const val MANIFEST_PATH = "/api/reader/manifest/"

// Asks for the links of 16 pages, the most the site gives, from this one
private fun getMachinePageUrl(baseUrl: String, chapterId: String, index: Int) = "$baseUrl$MANIFEST_PATH$chapterId?from=$index&count=16&machine=1"

@Serializable
class ManifestDto(private val images: List<ManifestImageDto>) {
    fun getLinks(baseUrl: String, chapterId: String) = images.associate { getMachinePageUrl(baseUrl, chapterId, it.index) to it.url }
}

@Serializable
class ManifestImageDto(
    val index: Int,
    val url: String,
)

@Serializable
class GenreListDto(private val items: List<GenreDto>) {
    // The site has some genres twice
    fun toGenres() = items.map { it.name }.distinct()
}

@Serializable
class GenreDto(val name: String)
