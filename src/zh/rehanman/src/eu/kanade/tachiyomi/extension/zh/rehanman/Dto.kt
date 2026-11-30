package eu.kanade.tachiyomi.extension.zh.rehanman

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class EntriesVariables(private val inputs: EntriesInput)

@Serializable
class EntriesInput(
    private val type: String,
    private val key: String?,
    private val genre: String?,
    private val genres: List<String>?,
    private val page: Int,
    private val limit: Int,
    private val adult: Boolean,
    @SerialName("is_hide") private val isHide: Boolean,
)

@Serializable
class EntryVariables(private val inputs: EntryInput)

@Serializable
class EntryInput(@SerialName("title_normalized") private val titleNormalized: String)

@Serializable
class GenresVariables(private val limit: Int)

@Serializable
class EntriesResponse(val entries: EntryPage)

@Serializable
class EntryPage(
    val docs: List<Entry>,
    val totalPages: Int,
)

@Serializable
class EntryResponse(val entry: Entry?)

@Serializable
class Entry(
    private val title: String,
    @SerialName("title_normalized") private val titleNormalized: String,
    private val thumbnail: String? = null,
    private val description: String? = null,
    private val status: String? = null,
    @SerialName("modified_date") private val modifiedDate: String? = null,
    private val authors: List<Name> = emptyList(),
    private val genres: List<Name> = emptyList(),
    @SerialName("entries_setting") private val settings: List<Setting> = emptyList(),
    @SerialName("entries_data") private val data: EntryData? = null,
) {
    fun toSManga(cdnUrl: String) = SManga.create().apply {
        url = titleNormalized
        title = this@Entry.title
        thumbnail_url = thumbnail?.let { "$cdnUrl/$it" }
        description = this@Entry.description
        author = authors.joinToString { it.name }.ifEmpty { null }
        genre = this@Entry.genres.joinToString { it.name }.ifEmpty { null }
        status = when (this@Entry.status) {
            "on-going" -> SManga.ONGOING
            "completed" -> SManga.COMPLETED
            else -> SManga.UNKNOWN
        }
    }

    fun toSChapterList(): List<SChapter> {
        val data = data ?: return emptyList()
        val premium = settings.firstOrNull()?.premium == true
        return data.chapters.map { chapter ->
            SChapter.create().apply {
                url = "/webtoon/$titleNormalized/${data.volumeName}/ch-${chapter.index + 1}"
                // The site gives the first two chapters of premium titles for free
                name = if (premium && chapter.index >= 2) "🔒 ${chapter.name}" else chapter.name
            }
        }.reversed().also { it.firstOrNull()?.date_upload = Instant.tryParse(modifiedDate) }
    }

    fun chapterImages(index: Int): List<String> = data?.chapters?.find { it.index == index }?.images.orEmpty()
}

@Serializable
class Name(val name: String)

@Serializable
class Setting(val premium: Boolean)

@Serializable
class EntryData(
    @SerialName("volume_name") val volumeName: String,
    val chapters: List<Chapter>,
)

@Serializable
class Chapter(
    val name: String,
    val index: Int,
    val images: List<String> = emptyList(),
)

@Serializable
class GenresResponse(val genres: List<Genre>)

@Serializable
class Genre(
    val name: String,
    val uid: String,
)
