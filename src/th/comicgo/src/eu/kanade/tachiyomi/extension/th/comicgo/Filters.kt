package eu.kanade.tachiyomi.extension.th.comicgo

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UrlFilter {
    fun addTo(url: HttpUrl.Builder)
}

open class SelectFilter(name: String, private val parameter: String, private val options: List<Pair<String, String?>>) :
    Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        options[state].second?.let { url.addQueryParameter(parameter, it) }
    }
}

class SortFilter :
    SelectFilter(
        "เรียงตาม",
        "sort",
        listOf(
            "เกี่ยวข้อง" to "relevance",
            "อัปเดตล่าสุด" to "latest",
            "ยอดนิยม" to "popular",
            "คะแนน" to "rating",
            "บุ๊กมาร์ก" to "bookmarks",
            "จำนวนตอน" to "chapters",
        ),
    )

class StatusFilter :
    SelectFilter(
        "สถานะ",
        "status",
        listOf(
            "ทั้งหมด" to null,
            "กำลังอัปเดต" to "ongoing",
            "จบแล้ว" to "completed",
            "พักการอัปเดต" to "hiatus",
            "ยกเลิก" to "cancelled",
            "เร็วๆ นี้" to "upcoming",
        ),
    )

class MinChaptersFilter :
    SelectFilter(
        "จำนวนตอนขั้นต่ำ",
        "minChapters",
        listOf("ทั้งหมด" to null, "10+" to "10", "50+" to "50", "100+" to "100"),
    )

class MinRatingFilter :
    SelectFilter(
        "คะแนนขั้นต่ำ",
        "minRating",
        listOf("ทั้งหมด" to null, "7+" to "7", "8+" to "8", "9+" to "9"),
    )

class TaxaMatchFilter :
    SelectFilter(
        "การจับคู่แนวที่เลือก",
        "taxaMatch",
        listOf("มีครบทุกแนว" to "all", "อย่างน้อย 1 แนว" to "any"),
    )

open class SwitchFilter(name: String, private val parameter: String) :
    Filter.CheckBox(name),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        if (state) url.addQueryParameter(parameter, "1")
    }
}

class SelfTranslatedFilter : SwitchFilter("เฉพาะแปลเอง", "selfTranslated")

class AdultFilter : SwitchFilter("เฉพาะเนื้อหาผู้ใหญ่ 18+", "adultOnly")

class TypeCheckBox(name: String, val type: String) : Filter.CheckBox(name)

class TypeFilter :
    Filter.Group<TypeCheckBox>("ประเภท", COMIC_TYPES.map { (type, name) -> TypeCheckBox(name, type) }),
    UrlFilter {
    // "type" takes a single value, "excludeTypes" a list
    override fun addTo(url: HttpUrl.Builder) {
        val (included, excluded) = state.partition { it.state }
        if (included.isNotEmpty()) url.addQueryParameter("excludeTypes", excluded.joinToString(",") { it.type })
    }
}

class TaxonOption(val taxon: Taxon) : Filter.TriState(taxon.name)

class TaxonFilter(name: String, options: List<Taxon>) : Filter.Group<TaxonOption>(name, options.map { TaxonOption(it) })

/** All kinds of taxa share one list to include and one to exclude. */
fun HttpUrl.Builder.addTaxa(filters: List<TaxonFilter>) {
    val options = filters.flatMap { it.state }
    addQueryParameter("taxa", options.filter { it.isIncluded() }.joinToString(",") { it.taxon.slug })
    addQueryParameter("excludeTaxa", options.filter { it.isExcluded() }.joinToString(",") { it.taxon.slug })
}

val COMIC_TYPES = mapOf(
    "manga" to "มังงะ",
    "manhwa" to "มังฮวา",
    "manhua" to "มังฮัว",
)

val TAXON_KINDS = mapOf(
    "genre" to "แนว",
    "tag" to "แท็ก",
    "trope" to "พล็อต",
    "theme" to "ธีม",
    "warning" to "คำเตือน",
)
