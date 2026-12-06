package eu.kanade.tachiyomi.extension.pt.imperiodabritannia

import eu.kanade.tachiyomi.multisrc.mangotheme.MangoTheme
import keiyoushi.annotation.Source
import keiyoushi.network.DEFAULT_CACHE_CONTROL
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.utils.asJsoup
import okhttp3.Headers
import okhttp3.Request

@Source
abstract class ImperioDaBritannia : MangoTheme() {

    override val cdnUrl = "https://cdn.imperiodabritannia.net"

    override val encryptionKey = "mangotoons_encryption_key_2025"

    override val webMangaPathSegment = "manga"

    override val apiUrl = "https://api.${baseUrl.substringAfterLast("/")}/api"

    override fun Headers.Builder.configureHeaders(): Headers.Builder = addMangoThemeHeaders()
        .set("X-API-Token", apiToken)
        .set("X-Brit-Cache", "true")
        .set("X-Noencryptionbritta", "1")

    private val apiToken: String by lazy {
        val url = client.newCall(
            Request.Builder()
                .url(baseUrl)
                .cacheControl(DEFAULT_CACHE_CONTROL)
                .fetch(Fetch.DOCUMENT)
                .build(),
        ).execute().asJsoup()
            .selectFirst("link[href*=env]")
            ?.absUrl("href") ?: return@lazy ""
        API_TOKEN_REGEX.find(
            client.newCall(
                Request.Builder()
                    .url(url)
                    .cacheControl(DEFAULT_CACHE_CONTROL)
                    .fetch(Fetch.SCRIPT)
                    .build(),
            ).execute().body.string(),
        )?.groupValues?.last() ?: ""
    }

    override fun getStatusFilterOptions() = ImperioDaBritanniaFilters.statusOptions

    override fun getFormatFilterOptions() = ImperioDaBritanniaFilters.formatOptions

    override fun getTagFilterOptions() = ImperioDaBritanniaFilters.tagOptions

    companion object {
        private val API_TOKEN_REGEX = """apiToken:.([^`]+)""".toRegex()
    }
}
