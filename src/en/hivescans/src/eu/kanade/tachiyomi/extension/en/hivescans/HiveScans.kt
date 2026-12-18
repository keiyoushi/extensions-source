package eu.kanade.tachiyomi.extension.en.hivescans

import eu.kanade.tachiyomi.multisrc.iken.Iken
import keiyoushi.annotation.Source
import keiyoushi.source.model.Page
import okhttp3.CacheControl
import okhttp3.Request

@Source
abstract class HiveScans : Iken() {

    override fun getImageRequest(page: Page): Request = Request.Builder()
        .url(page.imageUrl!!)
        .headers(headers)
        .cacheControl(CacheControl.Builder().noCache().build())
        .build()
}
