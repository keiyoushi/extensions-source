package eu.kanade.tachiyomi.extension.en.hivescans

import eu.kanade.tachiyomi.multisrc.iken.Iken
import eu.kanade.tachiyomi.network.GET
import keiyoushi.annotation.Source
import keiyoushi.source.model.Page
import okhttp3.CacheControl
import okhttp3.Request

@Source
abstract class HiveScans : Iken() {

    override fun getImageRequest(page: Page): Request = GET(
        page.imageUrl!!,
        headers,
        CacheControl.Builder().noCache().build(),
    )
}
