package eu.kanade.tachiyomi.extension.id.komiku

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UriFilter {
    fun addToUri(builder: HttpUrl.Builder)
}

class SortFilter :
    Filter.Select<String>("Urutkan", sorts.map { it.first }.toTypedArray()),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        builder.addQueryParameter("sort", sorts[state].second)
    }
}

class TermCheckBox(name: String, val slug: String) : Filter.CheckBox(name)

class TaxonomyFilter(private val key: String, label: String, terms: List<TermDto>) :
    Filter.Group<TermCheckBox>(label, terms.map { TermCheckBox(it.name, it.slug) }),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        val selected = state.filter { it.state }
        if (selected.isNotEmpty()) {
            builder.addQueryParameter(key, selected.joinToString(",") { it.slug })
        }
    }
}

private val sorts = listOf(
    "Chapter Terbaru" to "latest",
    "Komik Terbaru" to "new",
    "Populer" to "popular",
    "Sedang Tren" to "trending",
    "A-Z" to "title",
)
