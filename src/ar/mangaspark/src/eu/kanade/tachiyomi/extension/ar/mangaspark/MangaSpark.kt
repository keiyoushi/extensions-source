package eu.kanade.tachiyomi.extension.ar.mangaspark

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.network.answerWebShield
import okhttp3.OkHttpClient
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class MangaSpark : Madara() {
    override val chapterDateFormat = DateTimeFormatter.ofPattern("d MMMM، yyyy", Locale.forLanguageTag("ar"))
    override val chapterMode = ChapterMode.MangaAjax
    override val pageListParseSelector = "div.wp-manga-chapter-img img, div.reading-content img"

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = answerWebShield(intl["webshield_error"]) { client }
}
