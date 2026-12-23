package eu.kanade.tachiyomi.extension.en.readnanatsunotaizai7deadlysinsmangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadNanatsuNoTaizai7DeadlySinsMangaOnline : MangaCatalog() {
    override val sourceList = listOf(
        Pair("Four Horsemen of the Apocalypse", "four-horsemen-of-the-apocalypse"),
        Pair("7DS: School", "mayoe-nanatsu-no-taizai-gakuen"),
        Pair("7DS:7 Days", "nanatsu-no-taizai-seven-days"),
        Pair("7DS:Vampires", "nanatsu-no-taizai-vampires-of-edinburgh"),
        Pair("Queen of Altar", "the-queen-of-the-altar"),
        Pair("7DS: 7 Colors", "nanatsu-no-taizai-nanairo-no-tsuioku"),
        Pair("7DS x FT", "fairy-tail-x-nanatsu-no-taizai-christmas-special"),
        Pair("Kongou Banchou", "kongou-banchou"),
        Pair("7DS:7 Scars", "nanatsu-no-taizai-the-seven-scars-which-they-left-behind"),
        Pair("7 Deadly Sins", "nanatsu-no-taizai"),
        Pair("Mokushiroku no Yonkishi", "four-horsemen-of-the-apocalypse"),
    )
}
