package eu.kanade.tachiyomi.extension.tr.snscoeur

import eu.kanade.tachiyomi.multisrc.zeistmanga.Genre
import eu.kanade.tachiyomi.multisrc.zeistmanga.Status
import eu.kanade.tachiyomi.multisrc.zeistmanga.Type
import eu.kanade.tachiyomi.multisrc.zeistmanga.ZeistManga
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import org.jsoup.nodes.Document

@Source
abstract class Snscoeur : ZeistManga() {

    override val includedCategories = listOf("Seriler")

    // The translation's status: chapters keep coming after the original has ended
    override val statusSelectorList = listOf("Çeviri Durumu")
    override val statusOnGoingList = listOf("devam ediyor", "devam eden")
    override val statusCompletedList = listOf("tamamlandı", "final")
    override val statusHiatusList = listOf("ara verildi")

    override fun mangaDetailsParse(document: Document): SManga = super.mangaDetailsParse(document).apply {
        val info = document.select("#extra-info .y6x11p").associate { it.ownText() to it.select(".dt").text() }
        genres = info["Tür:"]?.split(",")?.map { it.trim() }.orEmpty()
        contentRating = if ("Yetişkin" in genres) SManga.ContentRating.Adults else null
        rating = SManga.Rating.of(document.selectFirst(".rating .num")?.text()?.removePrefix("Score ")?.toDoubleOrNull(), max = 10)
        extraInfo = listOf(SManga.ExtraInfo("Yükleme Tarihi", info["Yükleme Tarihi:"]))
    }

    override val useNewChapterFeed = true

    override val hasFilters = true
    override val hasLanguageFilter = false

    override fun getStatusList() = listOf(
        Status("Tümü", ""),
        Status("Devam Eden", "Devam Eden"),
        Status("Güncel", "Güncel"),
        Status("Final", "Final"),
        Status("Ara Verilen", "Ara Verilen"),
        Status("Yakında", "Yakında"),
    )

    override fun getTypeList() = listOf(
        Type("Tümü", ""),
        Type("Webtoon", "Webtoon"),
        Type("Manga", "Manga"),
        Type("Doujinshi", "DJ"),
    )

    override fun getGenreList() = listOf(
        "BL",
        "Dram",
        "Fantastik",
        "Gizem",
        "GL",
        "Komedi",
        "Korku",
        "Oneshot",
        "Romantik",
        "Shoujo Ai",
        "Shounen Ai",
        "Slice of Life",
        "Smut",
        "Tarihi",
        "Trajedi",
        "Yaoi",
        "Yetişkin",
        "Yuri",
    ).map { Genre(it, it) }
}
