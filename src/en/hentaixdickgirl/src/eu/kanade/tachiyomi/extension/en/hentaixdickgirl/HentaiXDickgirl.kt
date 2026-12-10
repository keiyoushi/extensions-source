package eu.kanade.tachiyomi.extension.en.hentaixdickgirl

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import keiyoushi.annotation.Source
import keiyoushi.source.model.SManga
import keiyoushi.source.model.UpdateStrategy
import org.jsoup.nodes.Document

@Source
abstract class HentaiXDickgirl : MadaraNoAjax() {
    override fun parseDetails(document: Document, id: String, preserveUrl: String?): SManga = super.parseDetails(document, id, preserveUrl).apply {
        updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
    }
}
