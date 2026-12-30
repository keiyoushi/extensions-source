package eu.kanade.tachiyomi.extension.all.mangasincensura

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl

@Serializable
class SeriesDto(
    val id: String,
    private val title: String,
    private val quote: String? = null,
    private val description: String? = null,
    private val rating: Double? = null,
    private val category: String? = null,
    private val subtitle: String? = null,
    private val covers: List<String> = emptyList(),
    private val totalChapters: Int,
    private val publishedLimit: Int? = null,
    private val freeLimit: Int? = null,
    private val isCompleted: Boolean = false,
    private val hasChapterZero: Boolean = false,
    private val storageSlug: String? = null,
) {
    val storageName get() = storageSlug ?: id

    fun toSManga(baseUrl: HttpUrl) = SManga.create().apply {
        url = "/manhwa_index?id=$id"
        title = this@SeriesDto.title
        thumbnailUrl = covers.firstOrNull()?.let { baseUrl.resolve(it)?.toString() }
        genres = (listOfNotNull(category) + subtitle?.split("•").orEmpty())
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        description = MarkdownDescription.Builder()
            .description(quote)
            .description(this@SeriesDto.description)
            .build()
        rating = SManga.Rating.of(this@SeriesDto.rating, max = 10)
        status = if (isCompleted) SManga.Status.COMPLETED else SManga.Status.ONGOING
    }

    // Chapters past the published limit are announced but not out yet
    fun toChapters(label: String) = ((publishedLimit ?: totalChapters) downTo (if (hasChapterZero) 0 else 1)).map { chapterNo ->
        SChapter.create().apply {
            url = "/chapter?manhwa=$id&cap=$chapterNo"
            name = "$label $chapterNo"
            contentAccess = if (isVip(chapterNo)) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open
            number = chapterNo.toDouble()
            // What reading needs, so that it doesn't load the catalogue again
            memo = buildJsonObject {
                put(STORAGE, storageName)
                put(VIP, isVip(chapterNo))
            }
        }
    }

    fun isVip(chapter: Int) = freeLimit != null && chapter > freeLimit

    companion object {
        const val STORAGE = "storage"
        const val VIP = "vip"
    }
}

@Serializable
class ManifestDto(val pages: List<ManifestPageDto>)

@Serializable
class ManifestPageDto(
    private val page: JsonPrimitive,
    private val file: String? = null,
) {
    // Older manifests name the file in "page", newer ones number the page and name the file in "file"
    val fileName get() = file ?: page.content
}
