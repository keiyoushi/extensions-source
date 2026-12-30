package eu.kanade.tachiyomi.extension.id.mgkomik

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UriFilter {
    fun addToUri(builder: HttpUrl.Builder)
}

open class SelectFilter(
    name: String,
    private val param: String,
    private val options: List<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        val value = options[state].second
        if (value.isNotEmpty()) {
            builder.addQueryParameter(param, value)
        }
    }
}

class SortFilter :
    SelectFilter(
        "Urutkan",
        "order",
        listOf(
            "Relevan" to "",
            "Update Terbaru" to "latest",
            "Trending" to "trending",
            "Paling Dilihat" to "views",
            "Rating" to "rating",
            "Chapter Terbanyak" to "chapters",
            "Baru Ditambahkan" to "new",
            "A-Z" to "alphabet",
            "Z-A" to "za",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Status",
        "status",
        listOf(
            "Semua" to "",
            "Ongoing" to "ongoing",
            "Completed" to "completed",
            "Hiatus" to "hiatus",
        ),
    )

class YearFilter(years: List<String>) :
    SelectFilter(
        "Tahun rilis",
        "year",
        listOf("Semua tahun" to "") + years.map { it to it },
    )

class OperatorFilter :
    SelectFilter(
        "Cocokan genre",
        "op",
        listOf(
            "Salah satu genre" to "",
            "Semua genre" to "and",
        ),
    )

class CheckBoxValue(name: String, val value: String) : Filter.CheckBox(name)

class TypeFilter :
    Filter.Group<CheckBoxValue>(
        "Tipe",
        listOf(
            CheckBoxValue("Manga", "manga"),
            CheckBoxValue("Manhwa", "manhwa"),
            CheckBoxValue("Manhua", "manhua"),
        ),
    ),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        state.filter { it.state }.forEach { builder.addQueryParameter("types[]", it.value) }
    }
}

class ProjectFilter :
    Filter.CheckBox("Project"),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        if (state) {
            builder.addQueryParameter("tag", "project")
        }
    }
}

open class NumberFilter(name: String, private val param: String) :
    Filter.Text(name),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        state.trim().toIntOrNull()?.takeIf { it > 0 }?.let { builder.addQueryParameter(param, it.toString()) }
    }
}

class MinChaptersFilter : NumberFilter("Jumlah chapter minimal", "chmin")

class MaxChaptersFilter : NumberFilter("Jumlah chapter maksimal", "chmax")

class GenreTriState(name: String, val value: String) : Filter.TriState(name)

class GenreFilter(genres: List<Pair<String, String>>) :
    Filter.Group<GenreTriState>("Genre", genres.map { (name, value) -> GenreTriState(name, value) }),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        state.forEach {
            when {
                it.isIncluded() -> builder.addQueryParameter("genres[]", it.value)
                it.isExcluded() -> builder.addQueryParameter("exclude[]", it.value)
            }
        }
    }
}
