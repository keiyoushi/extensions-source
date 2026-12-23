package eu.kanade.tachiyomi.extension.en.readbluelockmangaonline

import eu.kanade.tachiyomi.multisrc.mangacatalog.MangaCatalog
import keiyoushi.annotation.Source

@Source
abstract class ReadBlueLockMangaOnline : MangaCatalog() {
    override val sourceList = listOf(
        "Blue Lock" to "blue-lock",
        "Blue Lock: Episode Nagi" to "blue-lock-episode-nagi",
        "Another Blue Lock: Episode Omotesando" to "another-blue-lock-episode-omotesando",
        "Another Blue Lock: Episode Harajuku" to "another-blue-lock-episode-harajuku",
        "Blue Lock Full Color Selection" to "blue-lock-full-color-selection",
        "Blue Lock Character Book EGOIST BIBLE" to "blue-lock-character-book-egoist-bible",
        "Blue Lock Light Novel" to "blue-lock-light-novel",
        "Super Ball Girls" to "super-ball-girls",
        "Jagaaaaaan" to "jagaaaaaan",
        "Grashros" to "grashros",
        "We Did It" to "bokutachi-ga-yarimashita",
        "Billion Dogs" to "billion-dogs",
        "Like God Says" to "kamisama-no-iutoori",
        "As The Gods Will - The Second Series" to "kamisama-no-iutoori-ii",
        "As The Gods Will Zero" to "kamisama-no-iutoori-0",
        "Dolly Kill Kill" to "dolly-kill-kill",
        "Tesla Note" to "tesla-note",
        "Invisible Joe" to "invisible-joe",
        "Embers" to "embers",
        "Aoku Somero" to "aoku-somero",
    )
}
