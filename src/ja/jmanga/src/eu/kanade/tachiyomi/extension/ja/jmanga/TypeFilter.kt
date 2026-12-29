package eu.kanade.tachiyomi.extension.ja.jmanga

import eu.kanade.tachiyomi.multisrc.mangareader.MangaReader.UriPartFilter
import okhttp3.HttpUrl

class TypeFilter :
    UriPartFilter(
        "タイプ",
        "type",
        arrayOf(
            Pair("全て", "all"),
            Pair("Raw Manga", "Raw Manga"),
            Pair("女性マンガ", "女性マンガ"),
            Pair("少女マンガ", "少女マンガ"),
            Pair("少年マンガ", "少年マンガ"),
            Pair("青年マンガ", "青年マンガ"),
        ),
    ) {
    // The site finds nothing for a type unless its whole form is sent
    override fun addToUri(builder: HttpUrl.Builder) {
        super.addToUri(builder)
        builder.addQueryParameter("status", "all")
        builder.addQueryParameter("language", "all")
    }
}
