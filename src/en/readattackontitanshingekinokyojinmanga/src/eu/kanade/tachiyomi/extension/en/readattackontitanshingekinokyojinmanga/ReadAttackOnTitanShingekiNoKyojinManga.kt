package eu.kanade.tachiyomi.extension.en.readattackontitanshingekinokyojinmanga

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadAttackOnTitanShingekiNoKyojinManga : MangaCatalog() {
    override val sourceList = listOf(
        Pair("Shingeki No Kyojin", "shingeki-no-kyojin"),
        Pair("Colored", "shingeki-no-kyojin-colored"),
        Pair("Before the Fall", "shingeki-no-kyojin-before-the-fall"),
        Pair("Lost Girls", "shingeki-no-kyojin-lost-girls"),
        Pair("No Regrets", "attack-on-titan-no-regrets"),
        Pair("Junior High", "attack-on-titan-junior-high"),
        Pair("Guidebook", "attack-on-titan-guidebook-inside-outside"),
        Pair("Harsh Mistress", "attack-on-titan-harsh-mistress-of-the-city"),
        Pair("Anthology", "attack-on-titan-anthology"),
        Pair("Art Book", "attack-on-titan-exclusive-art-book"),
        Pair("Spoof", "spoof-on-titan"),
        Pair("No Regrets Colored", "attack-on-titan-no-regrets-colored"),
        Pair("BTF Light Novel", "attack-on-titan-before-the-fall-light-novel"),
        Pair("Best of SNK", "the-best-of-attack-on-titan-in-color"),
    )
}
