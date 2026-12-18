package eu.kanade.tachiyomi.extension.fr.fmteam

import eu.kanade.tachiyomi.multisrc.pizzareader.PizzaReader
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga

@Source
abstract class FMTEAM : PizzaReader() {
    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url.substringAfterLast('/')}"
}
