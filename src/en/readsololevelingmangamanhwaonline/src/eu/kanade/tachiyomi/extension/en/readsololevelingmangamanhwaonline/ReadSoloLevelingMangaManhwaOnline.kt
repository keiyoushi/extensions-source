package eu.kanade.tachiyomi.extension.en.readsololevelingmangamanhwaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga

@Source
abstract class ReadSoloLevelingMangaManhwaOnline : MangaCatalog() {
    override val sourceList = listOf(
        "Solo Leveling Manhwa" to "solo-leveling",
        "Solo Leveling Light Novel" to "solo-leveling-light-novel",
        "Solo Leveling : Ragnarok" to "solo-leveling-ragnarok",
        "SL: Ragnarok Novel" to "solo-leveling-ragnarok-novel",
    )

    // The site's old /manga/ URLs don't redirect to its /series/ ones
    private val seriesIds = mapOf(
        "solo-leveling" to "SLorg72dcac4836cc453fb76",
        "solo-leveling-light-novel" to "zKg8ulFDA2yxKstH3RGsWEOb",
        "solo-leveling-ragnarok" to "SLorg4bc753da1b92d602b39",
        "solo-leveling-ragnarok-novel" to "OnSYBIWKqQkHjInP8nUAwuy6",
    )

    // The light novel has a new slug on the site
    override fun mangaSlug(url: String) = super.mangaSlug(url).let { if (it == "solo-leveling-novel") "solo-leveling-light-novel" else it }

    override fun getMangaUrl(manga: SManga): String {
        val slug = mangaSlug(manga.url)
        return "$baseUrl/series/${seriesIds[slug]}/$slug"
    }
}
