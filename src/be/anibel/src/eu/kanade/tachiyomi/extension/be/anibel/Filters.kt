package eu.kanade.tachiyomi.extension.be.anibel

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull

val TYPES = mapOf(
    "manga" to "Манга",
    "manhwa" to "Манхва",
    "manhua" to "Манхуа",
)

val GENRES = mapOf(
    "action" to "экшн",
    "adventure" to "прыгоды",
    "cars" to "аўтамабілі",
    "comedy" to "камедыя",
    "dementia" to "вар'яцтва",
    "demons" to "дэманы",
    "drama" to "драма",
    "ecchi" to "эці",
    "fantasy" to "фэнтэзі",
    "game" to "гульні",
    "harem" to "гарэм",
    "hentai" to "хентай",
    "historical" to "гістарычнае",
    "horror" to "жахі",
    "josei" to "дзёсэй",
    "kids" to "дзеці",
    "magic" to "магія",
    "martial-arts" to "баявыя мастацтвы",
    "mecha" to "меха",
    "military" to "вайсковае",
    "music" to "музыка",
    "mystery" to "містыка",
    "parody" to "пародыя",
    "police" to "паліцыя",
    "psychological" to "псіхалагічнае",
    "romance" to "рамантыка",
    "samurai" to "самураі",
    "school" to "школа",
    "sci-fi" to "фантастыка",
    "seinen" to "сэйнэн",
    "shoujo" to "сёдзэ",
    "shoujo-ai" to "сёдзэ-ай",
    "shounen" to "сёнэн",
    "shounen-ai" to "сёнэн-ай",
    "slice-of-life" to "штодзённасць",
    "space" to "космас",
    "sports" to "спорт",
    "super-power" to "звыш сілы",
    "supernatural" to "звышнатуральнае",
    "thriller" to "трылер",
    "vampire" to "вампіры",
    "yaoi" to "яой",
    "yuri" to "юры",
    "detective" to "дэтэктыў",
    "gourmet" to "гурман",
    "job" to "праца",
    "erotica" to "эротыка",
)

private val STATUSES = listOf(
    "Усе" to null,
    "Выпускаецца" to "ongoing",
    "Завершана" to "finished",
)

class StatusFilter : Filter.Select<String>("Стан", STATUSES.map { it.first }.toTypedArray()) {
    val selected get() = STATUSES[state].second
}

class CheckBoxOption(name: String, val value: String) : Filter.CheckBox(name)

open class CheckBoxFilter(name: String, options: List<Pair<String, String>>) : Filter.Group<CheckBoxOption>(name, options.map { CheckBoxOption(it.first, it.second) }) {
    val checked get() = state.filter { it.state }.map { it.value }.ifEmpty { null }
}

class TypeFilter : CheckBoxFilter("Тып", TYPES.map { it.value to it.key })

class YearFilter(years: List<Int>) : CheckBoxFilter("Год", years.map { it.toString() to it.toString() })

class GenreFilter(genres: List<String>) : CheckBoxFilter("Жанры", genres.map { (GENRES[it] ?: it) to it })

class TranslatorFilter(names: List<String>) : CheckBoxFilter("Перакладчыкі", names.map { it to it })

class EditorFilter(names: List<String>) : CheckBoxFilter("Рэдактары", names.map { it to it })

class CleanerFilter(names: List<String>) : CheckBoxFilter("Клінеры", names.map { it to it })

class TypesetterFilter(names: List<String>) : CheckBoxFilter("Тайперы", names.map { it to it })

fun FilterList.toMediaFilters(query: String) = MediaFilters(
    query = query.trim().ifEmpty { null },
    status = firstInstance<StatusFilter>().selected,
    type = firstInstance<TypeFilter>().checked?.let { if ("manhwa" in it) it + "manhva" else it },
    year = firstInstanceOrNull<YearFilter>()?.checked?.map { it.toInt() },
    genres = firstInstanceOrNull<GenreFilter>()?.checked,
    translators = firstInstanceOrNull<TranslatorFilter>()?.checked,
    editors = firstInstanceOrNull<EditorFilter>()?.checked,
    cleanners = firstInstanceOrNull<CleanerFilter>()?.checked,
    typpers = firstInstanceOrNull<TypesetterFilter>()?.checked,
)
