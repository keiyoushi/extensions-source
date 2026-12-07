package eu.kanade.tachiyomi.extension.es.spicyscan

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlin.time.Instant

@Serializable
class FilterResponseDto(
    private val data: List<MangaDto>,
    private val meta: FilterMetaDto,
) {
    fun toMangasPage() = MangasPage(
        mangas = data.map { it.toSManga() },
        hasNextPage = meta.hasNextPage,
    )
}

@Serializable
class FilterMetaDto(
    @SerialName("current_page") private val currentPage: Int,
    @SerialName("last_page") private val lastPage: Int,
) {
    val hasNextPage get() = currentPage < lastPage
}

@Serializable
class SeriesResponseDto(
    @SerialName("serie") val series: MangaDto,
)

@Serializable
class PagesResponseDto(
    @SerialName("pageches")
    @Serializable(FirstobjOrObj::class)
    private val pages: ChapterImagesDto,
) {
    fun toPageList() = pages.toPageList()
}

@Serializable
class MangaDto(
    private val name: String,
    private val slug: String,
    @SerialName("sinopsis") private val synopsis: String?,
    @SerialName("urlImg") private val thumbnailUrl: String,
    private val stateId: Int?,
    @SerialName("genders") private val genres: List<GenreDto>?,
    private val chapters: List<ChapterDto>?,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = name
        thumbnailUrl = this@MangaDto.thumbnailUrl
    }

    fun toSMangaDetails() = toSManga().apply {
        description = synopsis
        status = stateId.toSMangaStatus()
        genre = this@MangaDto.genres?.joinToString(", ") { it.name }
        updateStrategy = status.toUpdateStrategy()
    }

    fun toSChapterList() = chapters.orEmpty().map { it.toSChapter(slug) }
}

@Serializable
class GenreDto(
    val name: String,
)

@Serializable
class ChapterDto(
    private val num: Float,
    private val slug: String,
    private val createdAt: String,
) {
    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        url = "$mangaSlug/$slug"
        name = "Capítulo $num"
        dateUpload = Instant.tryParse(createdAt)
        chapterNumber = num
    }
}

@Serializable
class ChapterImagesDto(
    @SerialName("urlImg") private val rawImages: String,
) {
    fun toPageList() = rawImages.parseAs<List<String>>().mapIndexed { index, url ->
        Page(index, imageUrl = url)
    }
}

// Get first item only in case of JsonArray

object FirstobjOrObj : JsonTransformingSerializer<ChapterImagesDto>(ChapterImagesDto.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement = if (element is JsonArray) element[0] else element
}

private fun Int?.toSMangaStatus(): SManga.Status = when (this) {
    1 -> SManga.Status.ONGOING
    2 -> SManga.Status.ON_HIATUS
    3, 5 -> SManga.Status.CANCELLED
    4 -> SManga.Status.COMPLETED
    else -> SManga.Status.UNKNOWN
}

private fun SManga.Status.toUpdateStrategy(): UpdateStrategy = when (this) {
    SManga.Status.COMPLETED -> UpdateStrategy.ONLY_FETCH_ONCE
    else -> UpdateStrategy.ALWAYS_UPDATE
}
