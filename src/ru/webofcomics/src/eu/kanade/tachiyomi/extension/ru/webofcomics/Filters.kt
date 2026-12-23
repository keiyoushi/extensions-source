package eu.kanade.tachiyomi.extension.ru.webofcomics

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.serialization.Serializable

@Serializable
class FilterOptions(
    val section: String,
    val name: String,
    val param: String,
    val options: List<Pair<String, String>>,
)

/** A part of the catalogue: its `comicsormanga` value and the ending of its field names. */
internal class Section(val name: String, val value: String, val fieldSuffix: String)

internal val SECTIONS = listOf(
    Section("Комиксы", "Comics", ""),
    Section("Манга", "Manga", "manga"),
    Section("Авторские комиксы", "Acomics", "acomics"),
)

internal fun getFilters(groups: List<FilterOptions>) = FilterList(
    buildList {
        add(Filter.Header("При поиске по названию не учитываются"))
        add(SortFilter())
        add(SectionFilter())
        // Both forms have the translation status
        groups.distinctBy { it.param to it.options }.forEach {
            val name = if (it.param == "translatestatus") it.name else "${it.section}: ${it.name.lowercase()}"
            add(OptionsFilter(name, it.param, it.options))
        }
        add(CharacterFilter())
        add(RangeFilter("Рейтинг", 10) { "r.multirating" })
        add(RangeFilter("Год (с выбранным разделом)", 9999) { "r.${it.yearField}" })
    },
)

private val Section?.yearField get() = "year" + (this?.fieldSuffix ?: "manga")

internal interface ParamFilter {
    fun addTo(params: MutableMap<String, MutableList<String>>, section: Section?)
}

private const val RELEASE_DATE = "releaseDate"

private val SORTS = listOf(
    "Популярность" to "rating",
    "Дата обновления" to "date",
    "Просмотры" to "news_read",
    "Рейтинг" to "d.multirating",
    "Комментарии" to "comm_num",
    "Дата выпуска" to RELEASE_DATE,
    "Алфавит" to "title",
)

internal class SortFilter(field: String = "rating") :
    Filter.Sort(
        "Сортировка",
        SORTS.map { it.first }.toTypedArray(),
        Selection(SORTS.indexOfFirst { it.second == field }, false),
    ) {
    fun field(section: Section?) = SORTS[state!!.index].second.let { if (it == RELEASE_DATE) "d.${section.yearField}" else it }

    val order get() = if (state!!.ascending) "asc" else "desc"
}

internal class SectionFilter : Filter.Select<String>("Раздел", arrayOf("Все") + SECTIONS.map { it.name }) {
    val selected get() = SECTIONS.getOrNull(state - 1)
}

internal class OptionFilter(name: String, val value: String) : Filter.TriState(name)

internal class OptionsFilter(name: String, private val param: String, options: List<Pair<String, String>>) :
    Filter.Group<OptionFilter>(name, options.map { OptionFilter(it.first, it.second) }),
    ParamFilter {
    override fun addTo(params: MutableMap<String, MutableList<String>>, section: Section?) {
        state.filterNot { it.isIgnored() }.forEach {
            params.getOrPut(if (it.isIncluded()) param else excludeParam(param)) { mutableListOf() } += it.value
        }
    }
}

internal fun excludeParam(param: String) = if (param == "o.cat") "!cat" else "v.$param"

internal class CharacterFilter :
    Filter.Text("Комиксы: персонаж (на английском)"),
    ParamFilter {
    override fun addTo(params: MutableMap<String, MutableList<String>>, section: Section?) {
        if (state.isNotBlank()) params["characters"] = mutableListOf(state.trim())
    }
}

internal class RangeFilter(name: String, private val max: Int, private val param: (section: Section?) -> String) :
    Filter.Group<RangeBound>(name, listOf(RangeBound("От"), RangeBound("До"))),
    ParamFilter {
    override fun addTo(params: MutableMap<String, MutableList<String>>, section: Section?) {
        val (from, to) = state.map { it.state.trim().toDoubleOrNull() }
        if (from == null && to == null) return
        params[param(section)] = mutableListOf("${from.orDefault(0)};${to.orDefault(max)}")
    }

    private fun Double?.orDefault(default: Int) = (this ?: default.toDouble()).toString().removeSuffix(".0")
}

internal class RangeBound(name: String) : Filter.Text(name)
