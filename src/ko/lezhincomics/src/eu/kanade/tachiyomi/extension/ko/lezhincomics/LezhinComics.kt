package eu.kanade.tachiyomi.extension.ko.lezhincomics

import eu.kanade.tachiyomi.multisrc.lezhincomics.LezhinComics
import eu.kanade.tachiyomi.multisrc.lezhincomics.SiteList
import keiyoushi.annotation.Source

@Source
abstract class LezhinComics : LezhinComics() {

    override val locale = "ko-KR"

    override val ownLists get() = listOf("만화 신작" to SiteList("dynamic", "name" to "comic_new"))
}
