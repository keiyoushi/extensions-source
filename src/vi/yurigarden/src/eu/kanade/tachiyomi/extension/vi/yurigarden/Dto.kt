package eu.kanade.tachiyomi.extension.vi.yurigarden

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
class ComicsResponse(
    val comics: List<Comic>,
    val totalPages: Int,
)

@Serializable
class TrendingComic(
    val id: Int,
    val image: String,
    val title: String,
)

@Serializable
class Comic(
    val id: Int,
    val title: String,
    val thumbnail: String?,
)

@Serializable
class ComicDetail(
    val id: Int,
    val title: String,
    val description: String?,
    val status: String?,
    val thumbnail: String?,
    val authors: List<Author>,
    val artists: List<Author>?,
    val genres: List<String> = emptyList(),
    val anotherNames: List<String>?,
    val r18: Boolean?,
    val views: Long?,
    val likes: Long?,
    val bookmarks: Long?,
    val updatedAt: Long?,
    val groups: List<ComicGroup>?,
)

@Serializable
class ComicGroup(
    val teams: List<Team> = emptyList(),
)

@Serializable
class Author(
    val name: String,
)

@Serializable
class ChapterData(
    val id: Int,
    val order: Double,
    val name: String,
    val volume: Double?,
    val publishedAt: Long,
    val team: Team?,
)

@Serializable
class Team(
    val name: String,
)

@Serializable
class ChapterDetail(
    val pages: List<PageData>,
)

@Serializable
class PageData(
    val url: String,
    val key: String?,
)

@Serializable
class EncryptedResponse(
    val encrypted: Boolean,
    val data: String?,
)

@Serializable
class SystemResources(
    val genres: Map<String, GenreResource>,
)

@Serializable
class GenreResource(
    val name: String,
    val slug: String,
)

@Serializable
class ServerFnNode(
    val s: JsonElement?,
    val p: ServerFnProps?,
)

@Serializable
class ServerFnProps(
    val k: List<String> = emptyList(),
    val v: List<ServerFnNode> = emptyList(),
)
