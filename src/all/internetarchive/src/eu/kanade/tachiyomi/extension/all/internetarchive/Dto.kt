package eu.kanade.tachiyomi.extension.all.internetarchive

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.toMangaLanguage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonTransformingSerializer
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import java.util.Locale

@Serializable
class SearchDto(
    val response: SearchResponseDto,
)

@Serializable
class SearchResponseDto(
    val numFound: Int,
    val docs: List<SearchDocDto>,
)

@Serializable
class SearchDocDto(
    private val identifier: String,
    private val title: String? = null,
) {
    fun toSManga(baseUrl: String) = title?.let {
        SManga.create().apply {
            url = identifier
            title = it
            thumbnailUrl = thumbnailUrl(baseUrl, identifier)
        }
    }
}

@Serializable
class ItemDto(
    val server: String? = null,
    val dir: String? = null,
    val files: List<FileDto> = emptyList(),
    val metadata: MetadataDto? = null,
    private val reviews: List<ReviewDto> = emptyList(),
) {
    fun toSManga(manga: SManga, baseUrl: String) = manga.apply {
        val metadata = metadata!!
        url = metadata.identifier
        title = metadata.title
        author = metadata.creator.joinToString().ifEmpty { null }
        genres = metadata.subject
            .flatMap { it.split(';') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        thumbnailUrl = thumbnailUrl(baseUrl, metadata.identifier)
        // Reviews posted without a rating carry 0 stars
        val stars = reviews.mapNotNull { review -> review.stars.toIntOrNull()?.takeIf { it > 0 } }
        description = MarkdownDescription.Builder()
            .info(metadata.language.joinToString())
            .description(Jsoup.parseBodyFragment(metadata.description.joinToString("<br>"), baseUrl).body())
            .links(listOf("License" to metadata.licenseurl))
            .build()
        rating = SManga.Rating.of(stars.average(), max = 5, votes = stars.size)
        language = metadata.language
            .flatMap { it.split(';', ',') }
            .mapNotNull { LANGUAGE_TAGS[it.trim().lowercase()] }
            .toMangaLanguage()
        extraInfo = listOf(
            SManga.ExtraInfo("Date", metadata.date),
            SManga.ExtraInfo("Publisher", metadata.publisher),
            SManga.ExtraInfo("Contributor", metadata.contributor),
            SManga.ExtraInfo("Notes", metadata.notes),
        )
    }

    fun toChapters(baseUrl: String): List<SChapter> {
        val metadata = metadata!!
        if (metadata.accessRestricted == "true") throw Exception("This item is lending-only on the Internet Archive")

        val byName = files.associateBy { it.name }
        val books = files.filter { it.format.startsWith("Single Page Processed") }
        val derived = books.mapNotNullTo(HashSet()) { it.original }

        val bookChapters = books.map { file ->
            val subPrefix = file.name.substringBeforeLast('_')
            val original = file.original?.let(byName::get)
            ChapterEntry(
                path = subPrefix,
                name = original?.title ?: subPrefix.substringAfterLast('/'),
                url = itemUrl(baseUrl, metadata.identifier, "details", subPrefix),
                date = (original ?: file).date,
            )
        }
        val archiveChapters = files
            .filter { it.source == "original" && it.format in ARCHIVE_FORMATS && it.name !in derived }
            .map { file ->
                ChapterEntry(
                    path = file.name,
                    name = file.title ?: file.name.substringAfterLast('/').substringBeforeLast('.'),
                    url = itemUrl(baseUrl, metadata.identifier, "download", file.name),
                    date = file.date,
                )
            }
        val imageChapters = files
            .filter { it.isImage }
            .groupBy { it.folder }
            .map { (dir, images) ->
                ChapterEntry(
                    path = dir,
                    name = dir.substringAfterLast('/').ifEmpty { "Images" },
                    url = itemUrl(baseUrl, metadata.identifier, "download", dir),
                    date = images.maxOf { it.date },
                )
            }

        return (bookChapters + archiveChapters + imageChapters)
            .sortedByDescending { naturalKey(it.path) }
            .map { entry ->
                SChapter.create().apply {
                    url = entry.url
                    name = entry.name
                    // Folder holding an edition or one uploader's set within the item
                    scanlators = listOfNotNull(entry.path.substringBeforeLast('/', "").substringAfterLast('/').ifEmpty { null })
                    dateUpload = entry.date
                }
            }
    }
}

private class ChapterEntry(
    val path: String,
    val name: String,
    val url: String,
    val date: Long,
)

@Serializable
class FileDto(
    val name: String,
    val source: String? = null,
    val format: String = "",
    val original: String? = null,
    val title: String? = null,
    private val mtime: String? = null,
) {
    val date get() = mtime?.toLongOrNull()?.times(1000) ?: 0L
    val isImage get() = source == "original" && format in IMAGE_FORMATS
    val folder get() = name.substringBeforeLast('/', "")
}

@Serializable
class MetadataDto(
    val identifier: String,
    val title: String,
    val mediatype: String? = null,
    @Serializable(with = StringListSerializer::class) val creator: List<String> = emptyList(),
    @Serializable(with = StringListSerializer::class) val contributor: List<String> = emptyList(),
    @Serializable(with = StringListSerializer::class) val publisher: List<String> = emptyList(),
    @Serializable(with = StringListSerializer::class) val subject: List<String> = emptyList(),
    @Serializable(with = StringListSerializer::class) val language: List<String> = emptyList(),
    @Serializable(with = StringListSerializer::class) val description: List<String> = emptyList(),
    @Serializable(with = StringListSerializer::class) val notes: List<String> = emptyList(),
    val date: String? = null,
    val licenseurl: String? = null,
    @SerialName("access-restricted-item") val accessRestricted: String? = null,
)

@Serializable
class ReviewDto(
    val stars: String,
)

@Serializable
class BookReaderDto(
    val data: BookReaderDataDto,
)

@Serializable
class BookReaderDataDto(
    val brOptions: BookReaderOptionsDto,
)

@Serializable
class BookReaderOptionsDto(
    val data: List<List<BookReaderPageDto>>,
)

@Serializable
class BookReaderPageDto(
    val uri: String,
)

/** Archive.org metadata fields hold a single value or a list of them. */
object StringListSerializer : JsonTransformingSerializer<List<String>>(ListSerializer(String.serializer())) {
    override fun transformDeserialize(element: JsonElement) = element as? JsonArray ?: JsonArray(listOf(element))
}

private val NUMBER_REGEX = Regex("""\d+""")

/** Sort key comparing the numbers in a file name as numbers (Volume 2 before Volume 10). */
fun naturalKey(name: String) = NUMBER_REGEX.replace(name.lowercase()) { it.value.padStart(20, '0') }

// Item languages are ISO 639 codes ("eng", "en") or English names, as BCP 47 tags
private val LANGUAGE_TAGS = Locale.getISOLanguages().flatMap { code ->
    val locale = Locale.forLanguageTag(code)
    val tag = locale.toLanguageTag()
    listOf(tag to tag, locale.isO3Language to tag, locale.getDisplayLanguage(Locale.ENGLISH).lowercase() to tag)
}.toMap()

private val ARCHIVE_FORMATS = setOf("Comic Book ZIP", "Comic Book RAR", "ZIP")
private val IMAGE_FORMATS = setOf("JPEG", "PNG", "Animated GIF")

private fun thumbnailUrl(baseUrl: String, identifier: String) = "$baseUrl/services/img/$identifier"

private fun itemUrl(baseUrl: String, identifier: String, kind: String, path: String) = baseUrl.toHttpUrl().newBuilder()
    .addPathSegment(kind)
    .addPathSegment(identifier)
    .apply { if (path.isNotEmpty()) addPathSegments(path) }
    .build()
    .encodedPath
