package eu.kanade.tachiyomi.extension.tr.moondaisyscans

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import keiyoushi.network.rateLimit
import okhttp3.OkHttpClient

@Source
abstract class MoonDaisyScans : MangaThemesia() {
    override fun OkHttpClient.Builder.configureClient() = rateLimit(3)

    // Novel chapters have no images
    override fun searchMangaSelector() = ".listupd .bs .bsx:not(:has(.novelabel))"
}
