package eu.kanade.tachiyomi.extension.en.readonepiecemangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadOnePieceMangaOnline : MangaCatalog() {
    override val sourceList = listOf(
        Pair("One Piece", "one-piece"),
        Pair("Colored", "one-piece-digital-colored-comics"),
        Pair("Soma x Sanji", "shokugeki-no-sanji-one-shot"),
        Pair("OP x Toriko", "one-piece-x-toriko"),
        Pair("Party", "one-piece-party"),
        Pair("DB x OP", "dragon-ball-x-one-piece"),
        Pair("Wanted!", "wanted-one-piece"),
        Pair("Ace's Story", "one-piece-ace-s-story"),
        Pair("Omake", "one-piece-omake"),
        Pair("Vivre Card", "vivre-card-databook"),
        Pair("Pirate Recipes", "one-piece-pirate-recipes"),
        Pair("Databook", "one-piece-databook"),
        Pair("Ace's Story Manga", "one-piece-ace-story-manga"),
        Pair("OP Academy", "one-piece-academy"),
        Pair("MONSTERS", "monsters"),
        Pair("Zoro Novel", "one-piece-novel-zoro"),
        Pair("OP in Love", "one-piece-in-love"),
        Pair("Heroines", "one-piece-novel-heroines"),
    )
}
