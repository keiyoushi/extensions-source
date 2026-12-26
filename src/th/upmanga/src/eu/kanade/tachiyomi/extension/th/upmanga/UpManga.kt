package eu.kanade.tachiyomi.extension.th.upmanga

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source

@Source
abstract class UpManga : MangaThemesia() {

    override val seriesArtistSelector = ".infotable tr:contains(ผู้เขียน) td:last-child"
}
