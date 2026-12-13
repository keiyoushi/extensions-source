package eu.kanade.tachiyomi.extension.en.readblackclovermangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup

@Source
abstract class ReadBlackCloverMangaOnline : MangaCatalog() {
    override val sourceList = listOf(
        Pair("Black Clover", "$baseUrl/manga/black-clover/"),
        Pair("Fan Colored", "$baseUrl/manga/black-clover-colored/"),
        Pair("Hungry Joker", "$baseUrl/manga/hungry-joker/"),
        Pair("Gaiden", "$baseUrl/manga/black-clover-gaiden-quartet-knights/"),
    )

    // The site's /manga/black-clover/ page redirects to an unrelated site, but the chapter
    // dropdown on every Black Clover chapter page still lists all chapters
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (mangaSlug(manga.url) != "black-clover") {
            return super.getMangaUpdate(manga, chapters, fetchDetails, fetchChapters)
        }
        val document = client.get("$baseUrl/chapter/black-clover-chapter-one-shot/", Fetch.DOCUMENT).asJsoup()
        val chapterList = document.selectFirst("select")!!.select("option[value*=/chapter/]").map { option ->
            SChapter.create().apply {
                name = option.text().replace("CH#", "Chapter")
                setUrlWithoutDomain(option.absUrl("value").removeSuffix("/") + "/")
            }
        }
        return SMangaUpdate(manga.apply { url = mangaSlug(url) }, chapterList)
    }
}
