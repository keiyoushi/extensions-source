package eu.kanade.tachiyomi.extension.fr.sushiscan

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.rateLimit
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.seconds

@Source
abstract class SushiScan : MangaThemesia() {
    override val mangaUrlDirectory = "/catalogue"
    override val datePattern = "d MMMM yyyy"

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2, 1.seconds)

    override val seriesAuthorSelector = ".infotable tr:contains(Auteur) td:last-child"
    override val seriesStatusSelector = ".infotable tr:contains(Statut) td:last-child"

    override val statusOptions = arrayOf(
        "Tout" to "",
        "En Cours" to "ongoing",
        "Terminé" to "completed",
        "Abandonné" to "hiatus",
        "En Pause" to "en pause",
    )

    override val typeFilterOptions = arrayOf(
        "Tout" to "",
        "Manga" to "manga",
        "Manhwa" to "manhwa",
        "Manhua" to "manhua",
        "Comics" to "comic",
        "Novel" to "light-novel",
        "Fanfiction" to "fanfiction",
        "BD" to "bande-dessinée",
        "Global-Manga" to "global-manga",
        "Artbook" to "artbook",
        "Anime-Comics" to "anime-comics",
        "Guidebook" to "guidebook",
    )

    // The site answers an author with an empty page
    override fun getFilterList(data: JsonElement?) = FilterList(super.getFilterList(data).filterNot { it is AuthorFilter })
}
