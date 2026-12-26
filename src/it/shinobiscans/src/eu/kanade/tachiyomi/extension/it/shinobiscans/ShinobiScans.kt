package eu.kanade.tachiyomi.extension.it.shinobiscans

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import okhttp3.OkHttpClient

@Source
abstract class ShinobiScans : Madara() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = answerWebShield()
}
