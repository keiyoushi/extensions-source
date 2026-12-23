package eu.kanade.tachiyomi.extension.en.readchainsawmanmangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadChainsawManMangaOnline : MangaCatalog() {
    override val sourceList = listOf(
        Pair("Chainsaw Man", "chainsaw-man"),
        Pair("17-21", "17-21-fujimoto-tatsuki-tanpenshuu"),
        Pair("Fire Punch", "fire-punch"),
        Pair("Nayuta", "yogen-no-nayuta"),
        Pair("Look Back", "look-back"),
        Pair("Light Novel", "chainsaw-man-buddy-stories"),
        Pair("Colored", "chainsaw-man-colored"),
        Pair("Listen to Song", "futsuu-ni-kiite-kure"),
        Pair("Goodbye, Eri", "sayonara-eri-goodbye-eri"),
        Pair("22-26", "22-26-fujimoto-tatsuki-tanpenshuu"),
        Pair("Chainsaw Man Colored", "chainsaw-man-colored"),
        Pair("Chainsaw Man: Buddy Stories", "chainsaw-man-buddy-stories"),
    )
}
