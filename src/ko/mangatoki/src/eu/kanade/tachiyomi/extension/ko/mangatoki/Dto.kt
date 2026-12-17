package eu.kanade.tachiyomi.extension.ko.mangatoki

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import kotlin.time.Instant

@Serializable
class MangaListDto(
    private val posts: List<MangaDto>,
    private val total: Int,
) {
    fun toMangasPage(page: Int, imageUrl: HttpUrl) = MangasPage(posts.map { it.toSManga(imageUrl) }, page * PAGE_SIZE < total)
}

@Serializable
class MangaDto(
    private val id: Int,
    private val title: String,
    private val image: String?,
    private val images: List<String> = emptyList(),
    private val tags: List<String> = emptyList(),
    @SerialName("created_at") private val createdAt: String?,
) {
    fun toSManga(imageUrl: HttpUrl) = SManga.create().apply {
        url = id.toString()
        title = this@MangaDto.title
        thumbnailUrl = image?.let { imageUrl.resolve(it)!!.toString() }
    }

    fun toDetails(imageUrl: HttpUrl) = toSManga(imageUrl).apply {
        val artists = tagValues("artist")
        author = artists.ifEmpty { tagValues("group") }.joinToString().ifEmpty { null }
        artist = artists.joinToString().ifEmpty { null }
        genres = tags.mapNotNull { tag ->
            val (namespace, value) = tag.split(':', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull tag.readable()
            when (namespace) {
                "female" -> "${value.readable()} ♀"
                "male" -> "${value.readable()} ♂"
                in DESCRIBED_NAMESPACES -> null
                else -> value.readable()
            }
        }
        extraInfo = listOf(
            SManga.ExtraInfo("Series", tagValues("series")),
            SManga.ExtraInfo("Characters", tagValues("character")),
            SManga.ExtraInfo("Groups", tagValues("group")),
            SManga.ExtraInfo("Pages", images.size.takeIf { it > 0 }?.toString()),
        )
        description = MarkdownDescription.Builder()
            .field("Type", tagValues("type"))
            .build()
        status = SManga.Status.COMPLETED
        updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
    }

    fun toChapter() = SChapter.create().apply {
        url = id.toString()
        name = "Chapter"
        scanlators = tagValues("group")
        dateUpload = Instant.tryParse(createdAt)
    }

    fun toPages(imageUrl: HttpUrl) = images.mapIndexed { index, path -> Page(index, imageUrl = imageUrl.resolve(path)!!.toString()) }

    private fun tagValues(namespace: String) = tags.filter { it.startsWith("$namespace:") }.map { it.substringAfter(':').readable() }
}

private fun String.readable() = replace('_', ' ')

private val DESCRIBED_NAMESPACES = setOf("artist", "group", "series", "character", "type")

const val PAGE_SIZE = 30
