package eu.kanade.tachiyomi.extension.it.shinobiscans

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.network.answerWebShield
import okhttp3.OkHttpClient
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

@Source
abstract class ShinobiScans : Madara() {

    override val chapterDateFormat: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("d MMMM yyyy")
        .toFormatter(Locale.ITALIAN)

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = answerWebShield(intl["webshield_error"]) { client }
}
