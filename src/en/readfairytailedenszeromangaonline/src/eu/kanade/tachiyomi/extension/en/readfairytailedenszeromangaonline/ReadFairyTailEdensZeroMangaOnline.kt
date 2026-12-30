package eu.kanade.tachiyomi.extension.en.readfairytailedenszeromangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadFairyTailEdensZeroMangaOnline : MangaCatalog() {
    override val sourceList = listOf(
        Pair("Eden's Zero", "edens-zero"),
        Pair("Fairy Tail", "fairy-tail"),
        Pair("FT Zero", "fairy-tail-zero"),
        Pair("FT City Hero", "fairy-tail-city-hero"),
        Pair("Hero’s", "heros"),
        Pair("FT Happy Adv", "fairy-tail-happys-grand-adventure"),
        Pair("FT 100 Year", "fairy-tail-100-years-quest"),
        Pair("FT Ice Trail", "fairy-tail-ice-trail"),
        Pair("FT x Taizai", "fairy-tail-x-nanatsu-no-taizai-christmas-special"),
        Pair("Parasyte x FT", "parasyte-x-fairy-tail"),
        Pair("Gaiden 1", "fairy-tail-gaiden-raigo-issen"),
        Pair("FT x Rave", "fairy-tail-x-rave"),
        Pair("Monster Hunter", "monster-hunter-orage"),
        Pair("Rave Master", "rave-master"),
        Pair("Dead Rock", "dead-rock"),
        Pair("Fairy Girls", "fairy-girls"),
        Pair("Gaiden 4", "fairy-tail-gaiden-raigo-issen"),
        Pair("Gaiden 2", "fairy-tail-gaiden-kengami-no-souryuu"),
        Pair("Gaiden 3", "fairy-tail-gaiden-road-knight"),
        Pair("FT x 7DS", "fairy-tail-x-nanatsu-no-taizai-christmas-special"),
    )
}
