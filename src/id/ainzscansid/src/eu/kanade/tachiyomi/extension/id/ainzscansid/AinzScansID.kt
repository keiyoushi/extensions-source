package eu.kanade.tachiyomi.extension.id.ainzscansid

import eu.kanade.tachiyomi.multisrc.loneseal.ChapterPagesResponseDto
import eu.kanade.tachiyomi.multisrc.loneseal.LoneSeal
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

private val adRegex = """99[5-9](?:-\d+)?\.\w+|00\.[01]\.jpg""".toRegex()
private val mainUrlRegex = """\bMAIN_URL\s*=\s*["']([^"']+)["']""".toRegex()

@Source
abstract class AinzScansID : LoneSeal() {
    override val apiUrl get() = "$baseUrl/api"
    override val includeProjectOnlyFilter = true
    override val overloadedGenres = super.overloadedGenres + setOf("adventure")

    // The current domain as ainzscans.net's script sets it; its markup lags behind
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> {
        val hub = client.get(HUB_URL, Fetch.DOCUMENT).body.string()
        return listOf(mainUrlRegex.find(hub)!!.groupValues[1])
    }

    override fun toPageList(dto: ChapterPagesResponseDto) = super.toPageList(dto)
        .filterNot { adRegex.matches(it.imageUrl!!.toHttpUrl().pathSegments.last()) }

    private companion object {
        const val HUB_URL = "https://www.ainzscans.net/"
    }
}
