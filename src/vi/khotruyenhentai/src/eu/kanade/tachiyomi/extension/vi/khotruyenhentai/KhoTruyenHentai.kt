package eu.kanade.tachiyomi.extension.vi.khotruyenhentai

import eu.kanade.tachiyomi.multisrc.khotruyen.ContentRating
import eu.kanade.tachiyomi.multisrc.khotruyen.KhoTruyen
import keiyoushi.annotation.Source

@Source
abstract class KhoTruyenHentai : KhoTruyen() {
    override val contentRating = ContentRating.NSFW
}
