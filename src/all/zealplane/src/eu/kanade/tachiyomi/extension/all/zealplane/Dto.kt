package eu.kanade.tachiyomi.extension.all.zealplane

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.Serializable

@Serializable
class ProjectDto(
    private val projectId: String,
    private val name: String,
    private val thumbnailImage: String?,
    private val coverImage: String?,
    private val author: String?,
    private val username: String?,
    private val creatorUsername: String?,
    private val tags: List<String>?,
    private val subtags: List<String>?,
    private val genre: String?,
    private val images: List<String>?,
    private val comicPages: List<String>?,
    val views: Int? = null,
    val updatedAt: String? = null,
    val description: String? = null,
) {
    val id: String get() = projectId

    val pageList: List<String>
        get() = images?.takeIf { it.isNotEmpty() } ?: comicPages.orEmpty()

    fun matches(query: String): Boolean = name.lowercase().contains(query) ||
        description?.lowercase()?.contains(query) == true ||
        tags.orEmpty().any { it.lowercase().contains(query) } ||
        subtags.orEmpty().any { it.lowercase().contains(query) } ||
        author?.lowercase()?.contains(query) == true

    fun toSManga(): SManga = SManga.create().apply {
        url = projectId
        title = name
        this.description = this@ProjectDto.description?.takeIf { it.isNotBlank() }
        this.thumbnail_url = thumbnailImage?.takeIf { it.isNotBlank() && it != "null" } ?: coverImage
        author = this@ProjectDto.author?.takeIf { it.isNotBlank() }
            ?: creatorUsername?.takeIf { it.isNotBlank() }
        artist = username?.takeIf { it.isNotBlank() }
        genre = (tags.orEmpty() + subtags.orEmpty() + listOfNotNull(this@ProjectDto.genre))
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString()
        status = SManga.UNKNOWN
    }

    fun toSChapter(): SChapter = SChapter.create().apply {
        url = projectId
        name = "Chapter 1"
        chapter_number = 1f
    }
}

@Serializable
class ProjectResponse(
    val project: ProjectDto,
)
