package eu.kanade.tachiyomi.extension.en.gakamangas

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.network.answerWebShield
import okhttp3.OkHttpClient

@Source
abstract class GakaMangas : Madara() {
    override val filterNonMangaItems = false
    override val chapterMode = ChapterMode.MangaAjax

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = answerWebShield(intl["webshield_error"]) { client }
}
