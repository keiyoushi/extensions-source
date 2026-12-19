package eu.kanade.tachiyomi.extension.en.myhentaicomics

import eu.kanade.tachiyomi.source.model.Filter
import kotlinx.serialization.Serializable

internal open class UriPartFilter(
    displayName: String,
    private val vals: Array<Pair<String, String>>,
) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}

// /search expects sorting values rather than the old listing paths.
internal class SortFilter :
    UriPartFilter(
        "Sort By",
        arrayOf(
            Pair("Newest", ""),
            Pair("Most Viewed", "views"),
            Pair("Most Favorited", "favorite"),
            Pair("Most Commented", "comments"),
            Pair("Longest", "amount"),
        ),
    )

internal class TagCheckBox(name: String, val id: String) : Filter.CheckBox(name)

internal class TagCheckBoxGroup(name: String, tags: List<NamedTag>) : Filter.Group<TagCheckBox>(name, tags.map { TagCheckBox(it.name, it.value) })

internal class NameFilter : Filter.Text("Artist / Parody")

@Serializable
internal class TagOption(
    val id: Long,
    val text: String,
)

@Serializable
internal class NamedTag(
    val name: String,
    val value: String,
)

@Serializable
internal class FilterData(
    val categories: List<NamedTag>,
    val groups: List<NamedTag>,
)
