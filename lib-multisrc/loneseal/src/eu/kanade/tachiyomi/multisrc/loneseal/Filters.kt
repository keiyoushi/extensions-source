package eu.kanade.tachiyomi.multisrc.loneseal

import eu.kanade.tachiyomi.source.model.Filter
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl

interface UriQueryFilter {
    fun addToQuery(builder: HttpUrl.Builder)
}

open class SelectFilter(
    displayName: String,
    private val field: String,
    private val vals: Array<Pair<String, String?>>,
    defaultState: Int = 0,
) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray(), defaultState),
    UriQueryFilter {
    override fun addToQuery(builder: HttpUrl.Builder) {
        vals[state].second?.let { builder.addQueryParameter(field, it) }
    }
}

class TextFilter(name: String, private val queryKey: String) :
    Filter.Text(name),
    UriQueryFilter {
    override fun addToQuery(builder: HttpUrl.Builder) {
        state.takeIf { it.isNotBlank() }?.let { builder.addQueryParameter(queryKey, it) }
    }
}

class CheckBoxFilter(name: String, private val queryKey: String) :
    Filter.CheckBox(name),
    UriQueryFilter {
    override fun addToQuery(builder: HttpUrl.Builder) {
        if (state) builder.addQueryParameter(queryKey, "1")
    }
}

internal val sortOptions: Array<Pair<String, String?>> = arrayOf(
    "Latest" to "latest",
    "New" to "new",
    "Top Views" to "views",
    "Top Rate" to "rate",
    "Top Bookmark" to "bookmark",
    "Title A-Z" to "az",
    "Title Z-A" to "za",
)

internal val orderOptions: Array<Pair<String, String?>> = arrayOf(
    "Descending" to "desc",
    "Ascending" to "asc",
)

internal val statusOptions: Array<Pair<String, String?>> = arrayOf(
    "All" to null,
    "Ongoing" to "ONGOING",
    "Completed" to "COMPLETED",
    "Hiatus" to "HIATUS",
)

internal val typeOptions: Array<Pair<String, String?>> = arrayOf(
    "All" to null,
    "Manga" to "MANGA",
    "Manhwa" to "MANHWA",
    "Manhua" to "MANHUA",
)

internal val colorOptions: Array<Pair<String, String?>> = arrayOf(
    "All" to null,
    "Full Color" to "FULL_COLOR",
    "B&W" to "BW",
)

internal val readingOptions: Array<Pair<String, String?>> = arrayOf(
    "All" to null,
    "Vertical Scroll" to "VERTICAL_SCROLL",
    "Page" to "PAGE",
)

internal val orientationOptions: Array<Pair<String, String?>> = arrayOf(
    "All" to null,
    "BL" to "BL",
    "Straight" to "ST",
)

internal val seriesTagOptions: Array<Pair<String, String?>> = arrayOf(
    "All" to null,
    "ST8" to "ST8",
    "BL" to "BL",
)

internal fun genreOptions(data: JsonElement?, overloadedGenres: Set<String>): Array<Pair<String, String?>>? {
    val genres = data?.parseAs<List<GenreDto>>()?.takeIf { it.isNotEmpty() } ?: return null
    return buildList {
        add("All" to null)
        genres.filterNot { it.slug.isEmpty() || it.slug in overloadedGenres }.forEach { add(it.name to it.slug) }
    }.toTypedArray()
}
