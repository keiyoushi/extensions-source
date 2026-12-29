package eu.kanade.tachiyomi.extension.en.lezhincomics

import eu.kanade.tachiyomi.multisrc.lezhincomics.LezhinComics
import keiyoushi.annotation.Source

@Source
abstract class LezhinComics : LezhinComics() {

    override val locale = "en-US"
}
