package eu.kanade.tachiyomi.extension.ja.mangarw

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

internal interface QueryFilter {
    fun applyTo(builder: HttpUrl.Builder)
}

internal open class UriPartFilter(
    displayName: String,
    val queryParam: String,
    private val vals: Array<Pair<String, String>>,
) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()),
    QueryFilter {

    override fun applyTo(builder: HttpUrl.Builder) {
        val value = vals[state].second
        if (value.isNotEmpty()) builder.addQueryParameter(queryParam, value)
    }
}

internal class SortFilter :
    UriPartFilter(
        "並び替え",
        "sort",
        arrayOf(
            "最新更新" to "",
            "今日のトップ" to "views_day",
            "トップ週" to "views_week",
            "トップ月" to "views_month",
        ),
    )

internal class StatusFilter :
    UriPartFilter(
        "ステータス",
        "status",
        arrayOf(
            "すべて" to "",
            "進行中" to "1",
            "完了" to "2",
        ),
    )

internal class TypeFilter :
    UriPartFilter(
        "タイプ",
        "type",
        arrayOf(
            "すべて" to "",
            "漫画" to "manga",
            "スマートーン" to "smartoon",
        ),
    )

internal class AdultFilter :
    Filter.CheckBox("18+ コンテンツ"),
    QueryFilter {

    override fun applyTo(builder: HttpUrl.Builder) {
        if (state) builder.addQueryParameter("isAdult", "true")
    }
}
