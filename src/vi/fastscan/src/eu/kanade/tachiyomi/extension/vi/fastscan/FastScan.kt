package eu.kanade.tachiyomi.extension.vi.fastscan

import eu.kanade.tachiyomi.multisrc.fastscan.FastScan
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import okhttp3.OkHttpClient

@Source
abstract class FastScan : FastScan() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .selectFirst("h3:contains(liên quan)")
        ?.nextElementSibling()
        ?.select("ul.list_grid.grid > li")
        .orEmpty()
        .map { it.toSManga() }
        .distinctBy { it.url }
}
