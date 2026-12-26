package eu.kanade.tachiyomi.extension.en.mangatellers

import eu.kanade.tachiyomi.multisrc.foolslide.FoolSlide
import keiyoushi.annotation.Source
import keiyoushi.lib.webshield.answerWebShield
import okhttp3.OkHttpClient

@Source
abstract class Mangatellers : FoolSlide() {

    override fun OkHttpClient.Builder.configureClient() = sendAdultForm().answerWebShield("Couldn't pass the site's bot check") { client }
}
