package eu.kanade.tachiyomi.extension.pt.yuriverso

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.utils.firstInstanceOrNull
import okhttp3.FormBody

internal class TextFilter(name: String, val taxonomy: String) : Filter.Text(name)

internal open class OptionFilter(name: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    fun value() = options.getOrNull(state)?.second.orEmpty()
}

internal class SortFilter(name: String, options: List<Pair<String, String>>) : OptionFilter(name, options)

internal class AdultFilter(name: String, options: List<Pair<String, String>>) : OptionFilter(name, options)

internal class TypeFilter :
    OptionFilter(
        "Tipo",
        listOf(
            "Todos" to "",
            "Mangá" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
            "HQ" to "hq",
            "Comic" to "comic",
            "Doujinshi" to "doujin",
        ),
    )

internal open class TagCheckBox(name: String, val value: String) : Filter.CheckBox(name)

/** Sits inside the genre group but is not a genre, hence the empty value. */
internal class AllGenresBox : TagCheckBox("Exigir todos os gêneros marcados", "")

internal open class TagGroup(name: String, options: List<Pair<String, String>>, leading: List<TagCheckBox> = emptyList()) : Filter.Group<TagCheckBox>(name, leading + options.map { TagCheckBox(it.first, it.second) }) {
    fun checked() = state.filter { it.state && it.value.isNotEmpty() }.map { it.value }
}

internal class StatusFilter(name: String, options: List<Pair<String, String>>) : TagGroup(name, options)

internal class GenreFilter(name: String, options: List<Pair<String, String>>) : TagGroup(name, options, listOf(AllGenresBox())) {
    fun requiresAll() = state.any { it is AllGenresBox && it.state }
}

/** Whether anything other than the sort order is set. */
internal fun FilterList.narrows() = any {
    when (it) {
        is TextFilter -> it.state.isNotBlank()
        is TypeFilter -> it.value().isNotEmpty()
        is AdultFilter -> it.value().isNotEmpty()
        is TagGroup -> it.checked().isNotEmpty()
        else -> false
    }
}

internal fun FormBody.Builder.addFilters(filters: FilterList) {
    filters.filterIsInstance<TextFilter>().forEach {
        if (it.state.isNotBlank()) addTaxonomy(it.taxonomy, "name", listOf(it.state.trim()))
    }

    val genres = filters.firstInstanceOrNull<GenreFilter>()?.checked().orEmpty()
    if (genres.isNotEmpty()) {
        addTaxonomy("wp-manga-genre", "slug", genres)
        if (filters.firstInstanceOrNull<GenreFilter>()?.requiresAll() == true) {
            add("vars[tax_query][wp-manga-genre][operator]", "AND")
        }
    }

    // Free text on the site, so match part of it
    val type = filters.firstInstanceOrNull<TypeFilter>()?.value().orEmpty()
    if (type.isNotEmpty()) {
        add("vars[meta_query][type][key]", "_wp_manga_type")
        add("vars[meta_query][type][value]", type)
        add("vars[meta_query][type][compare]", "LIKE")
    }

    val statuses = filters.firstInstanceOrNull<StatusFilter>()?.checked().orEmpty()
    if (statuses.isNotEmpty()) {
        add("vars[meta_query][status][key]", "_wp_manga_status")
        add("vars[meta_query][status][compare]", "IN")
        statuses.forEachIndexed { i, status -> add("vars[meta_query][status][value][$i]", status) }
    }

    // The site stores an empty value on non-adult entries, so the theme's "exists" checks fail
    val adult = filters.firstInstanceOrNull<AdultFilter>()?.value().orEmpty()
    if (adult.isNotEmpty()) {
        add("vars[meta_query][adult][key]", "manga_adult_content")
        add("vars[meta_query][adult][value]", "")
        add("vars[meta_query][adult][compare]", if (adult == "0") "=" else "!=")
    }
}

private fun FormBody.Builder.addTaxonomy(taxonomy: String, field: String, terms: List<String>) {
    add("vars[tax_query][$taxonomy][taxonomy]", taxonomy)
    add("vars[tax_query][$taxonomy][field]", field)
    terms.forEachIndexed { i, term -> add("vars[tax_query][$taxonomy][terms][$i]", term) }
}

internal fun FormBody.Builder.addSort(sort: String) {
    when (sort) {
        "latest" -> addMetaSort("_latest_update")
        "views" -> addMetaSort("_wp_manga_views")
        "alphabet" -> {
            add("vars[orderby]", "post_title")
            add("vars[order]", "ASC")
        }
        "new-manga" -> {
            add("vars[orderby]", "date")
            add("vars[order]", "DESC")
        }
        "rating" -> {
            add("vars[meta_query][query_average_reviews][key]", "_manga_avarage_reviews")
            add("vars[meta_query][query_average_reviews][compare]", "EXISTS")
            add("vars[meta_query][query_total_reviews][key]", "_manga_total_votes")
            add("vars[meta_query][query_total_reviews][compare]", "EXISTS")
            add("vars[orderby][query_average_reviews]", "DESC")
            add("vars[orderby][query_total_reviews]", "DESC")
        }
    }
}

private fun FormBody.Builder.addMetaSort(key: String) {
    add("vars[orderby]", "meta_value_num")
    add("vars[meta_key]", key)
    add("vars[order]", "DESC")
}
