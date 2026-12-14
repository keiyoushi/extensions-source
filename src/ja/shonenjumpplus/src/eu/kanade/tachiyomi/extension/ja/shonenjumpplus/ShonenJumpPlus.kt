package eu.kanade.tachiyomi.extension.ja.shonenjumpplus

import eu.kanade.tachiyomi.multisrc.gigaviewer.GigaViewer
import eu.kanade.tachiyomi.multisrc.gigaviewer.Magazine
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import java.time.LocalDate
import java.time.ZoneId

@Source
abstract class ShonenJumpPlus : GigaViewer() {
    override val magazines = listOf(
        Magazine("13933686331636289886", "週刊少年ジャンプ"),
        Magazine("3270296674393059011", "ジャンプSQ."),
        Magazine("3270296674393024344", "ウルトラジャンプ"),
    )

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val mangas = fetchSeriesPage("", "ul.series-list li a")
        return MangasPage(mangas, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val dayOfWeek = LocalDate.now(ZoneId.of("Asia/Tokyo")).dayOfWeek.name.lowercase()
        val mangas = fetchSeriesPage("", "h2.series-list-date-week.$dayOfWeek + ul.series-list li a")
        return MangasPage(mangas, false)
    }

    override suspend fun fetchCollection(ids: List<String>): List<SManga> = fetchSeriesPage(ids.single(), "ul.series-list li a")

    private suspend fun fetchSeriesPage(path: String, selector: String): List<SManga> = client.get("$baseUrl/series$path", Fetch.DOCUMENT).asJsoup().select(selector).map { element ->
        val thumbnail = element.selectFirst("div.series-list-thumb img")?.absUrl("data-src")
        SManga(
            url = "",
            title = element.selectFirst("h2.series-list-title")!!.text(),
            thumbnailUrl = thumbnail,
        ).apply { setSeriesUrl(element.absUrl("href"), thumbnail) }
    }.distinctBy { it.url }

    override fun getFilterOptions() = listOf(
        "ジャンプ＋連載一覧" to listOf(""),
        "ジャンプ＋読切シリーズ" to listOf("/oneshot"),
        "連載終了作品" to listOf("/finished"),
        "雑誌" to magazines.map { it.url },
    )
}
