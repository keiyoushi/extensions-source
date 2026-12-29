package eu.kanade.tachiyomi.extension.ar.mangalek

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.network.answerWebShield
import keiyoushi.utils.tryParseDate
import okhttp3.OkHttpClient
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Mangalek : Madara() {

    override val filterNonMangaItems get() = false

    override val chapterMode = ChapterMode.MangaAjax

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = answerWebShield(intl["webshield_error"]) { client }

    override val chapterDateFormat = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.forLanguageTag("ar"))
    private val isoDateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)

    override fun parseChapterDate(date: String?) = super.parseChapterDate(date).takeIf {
        it != 0L
    } ?: isoDateFormat.tryParseDate(date)
}
