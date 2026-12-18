package eu.kanade.tachiyomi.extension.tr.summertoon

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import keiyoushi.network.rateLimit
import keiyoushi.source.model.Page
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class SummerToon : MangaThemesia() {
    override fun OkHttpClient.Builder.configureClient() = rateLimit(1, 1.seconds)

    override val statusOptions = arrayOf(
        intl["status_filter_option_all"] to "",
        "Devam Ediyor" to "ongoing",
        "Güncel" to "current",
        "Tamamlandı" to "completed",
        "Sezon Finali" to "season_final",
        "Bırakıldı" to "dropped",
    )

    // The value comes after an icon that is also an <i>
    override val seriesStatusSelector = ".tsinfo .imptdt:contains(Durum) > i"

    override fun String?.parseStatus() = when (this?.lowercase()) {
        "devam ediyor", "güncel" -> SManga.Status.ONGOING
        "tamamlandı" -> SManga.Status.COMPLETED
        "sezon finali" -> SManga.Status.ON_HIATUS
        "bırakıldı" -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }

    override fun chapterFromElement(element: Element) = super.chapterFromElement(element).apply {
        dateUpload = Instant.tryParse(element.selectFirst("time.chapterdate")?.attr("datetime"))
    }

    // Members-only chapters show a sign-in prompt in place of the pages
    override fun pageListParse(document: Document): List<Page> {
        if (document.selectFirst("#readerarea .wmcp-paywall-wrapper") != null) return emptyList()
        return super.pageListParse(document)
    }
}
