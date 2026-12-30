package eu.kanade.tachiyomi.extension.all.toomics

import eu.kanade.tachiyomi.source.model.Filter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URLDecoder

class GenreFilter(name: String, all: String, private val genres: List<Genre>) : Filter.Select<String>(name, arrayOf(all) + genres.map { it.name }) {
    val selected: String? get() = genres.getOrNull(state - 1)?.path
}

class TagFilter(name: String, all: String, private val tags: List<Tag>) : Filter.Select<String>(name, arrayOf(all) + tags.map { it.name }) {
    val selected: String? get() = tags.getOrNull(state - 1)?.id
}

@Serializable
class FilterData(
    val genres: List<Genre>,
    val tags: List<Tag>,
)

@Serializable
class Genre(
    val name: String,
    val path: String,
)

@Serializable
class Tag(
    @SerialName("tag_idx") val id: String,
    @SerialName("name") private val encodedName: String,
) {
    val name: String get() = URLDecoder.decode(encodedName, Charsets.UTF_8.name())
}
