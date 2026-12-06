package eu.kanade.tachiyomi.extension.es.homocdrs

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.parser.Parser
import java.io.IOException
import java.text.Normalizer
import kotlin.time.Clock

@Source
abstract class HOMOcdrs : KeiSource() {

    override val supportsLatest = false
    override val supportRelatedMangasBySearch = true

    private val imageOrigin get() = "https://img.${baseUrl.toHttpUrl().host}"
    private val apiUrl = "$API_URL/rest/v1".toHttpUrl()
    private val apiHeaders get() = headersBuilder()
        .set("apikey", API_KEY)
        .set("Accept", "application/json")
        .build()

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2) { it.host == apiUrl.host }

    override suspend fun getPopularManga(page: Int) = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestUpdates(page: Int) = throw UnsupportedOperationException()

    override fun getFilterList(data: JsonElement?) = FilterList(StatusFilter(), SortFilter(), AdultFilter())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val status = filters.firstInstanceOrNull<StatusFilter>()?.selected
        val sort = filters.firstInstanceOrNull<SortFilter>()?.selected ?: "created_at.desc"
        val adult = filters.firstInstanceOrNull<AdultFilter>()?.selected
        val entries = series(
            "type" to COMIC_TYPES,
            "order" to "$sort,id.asc",
            "limit" to (PAGE_SIZE + 1).toString(),
            "offset" to ((page - 1L) * PAGE_SIZE).toString(),
            *listOfNotNull(
                status?.let { "status" to it },
                adult?.let { "genres" to it },
                query.toSearchCondition()?.let { "and" to it },
            ).toTypedArray(),
            select = LIST_FIELDS,
        )
        return MangasPage(entries.take(PAGE_SIZE).map { it.toSManga(imageOrigin) }, entries.size > PAGE_SIZE)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        if (segments.firstOrNull() != "serie" && segments.firstOrNull() != "leer") return null
        val key = segments.getOrNull(1)?.takeIf(String::isNotBlank) ?: return null
        // The site routes an exact id first, then falls back to the slug it builds from each title
        val id = key.substringAfterLast("--")
        val entry = if (SERIES_ID.matches(id)) {
            series("type" to COMIC_TYPES, "id" to "eq.$id", "limit" to "1").firstOrNull()
        } else {
            series("type" to COMIC_TYPES, "limit" to "1000").firstOrNull { it.title.slug() == key }
        } ?: return null
        return entry.toSManga(imageOrigin).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/serie/${manga.url}"

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val entry = if (fetchDetails || fetchChapters) {
            series("id" to "eq.${manga.url}", "limit" to "1").firstOrNull()
        } else {
            null
        }
        return SMangaUpdate(
            manga = {
                if (fetchDetails) {
                    entry?.toSManga(imageOrigin) ?: throw IOException("No se encontró la serie")
                } else {
                    manga
                }
            },
            chapters = {
                if (fetchChapters) {
                    val now = Clock.System.now().toEpochMilliseconds()
                    getRows<ChapterDto>(
                        "chapters",
                        "id,series_id,number,title,publish_at,created_at",
                        "series_id" to "eq.${manga.url}",
                        "status" to "eq.published",
                        "order" to "number.desc,created_at.desc,id.desc",
                        "limit" to "1000",
                    ).filter { it.date <= now }.map { it.toSChapter(entry?.editorial?.volumeFor(it.number)) }
                } else {
                    chapters
                }
            },
        )
    }

    override fun getChapterUrl(chapter: SChapter) = chapter.memo["path"]?.stringOrNull?.let { baseUrl + it } ?: baseUrl

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val pages = getRows<PageDto>(
            "chapter_pages",
            "image_url",
            "chapter_id" to "eq.${chapter.url}",
            "order" to "position.asc",
            "limit" to "1000",
        )
        return pages.mapIndexed { index, page -> Page(index, imageUrl = page.imageUrl.toMediaUrl(imageOrigin)) }
    }

    private suspend fun series(vararg parameters: Pair<String, String>, select: String = SERIES_FIELDS) = getRows<SeriesDto>("series", select, "publication_status" to "eq.published", *parameters)

    private suspend inline fun <reified T> getRows(table: String, select: String, vararg parameters: Pair<String, String>): List<T> {
        val url = apiUrl.newBuilder().addPathSegment(table).addQueryParameter("select", select).apply {
            parameters.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        return client.get(url, apiHeaders, Fetch.XHR).parseAs()
    }

    private fun String.toSearchCondition(): String? {
        val terms = trim().split(WHITESPACE).filter(String::isNotEmpty)
        if (terms.isEmpty()) return null
        return terms.joinToString(",", "(", ")") { term ->
            val pattern = JsonPrimitive(term.toSearchPattern())
            "or(title.imatch.$pattern,alt_title.imatch.$pattern,author.imatch.$pattern)"
        }
    }

    // Case- and accent-insensitive POSIX pattern, matching the site's own accent-folded search
    private fun String.toSearchPattern() = buildString {
        Normalizer.normalize(this@toSearchPattern, Normalizer.Form.NFKD).replace(DIACRITICS, "").forEach { character ->
            val accents = SEARCH_ACCENTS[character.lowercaseChar()]
            when {
                accents != null -> append("[$accents]")
                character in REGEX_SPECIAL -> append('\\').append(character)
                else -> append(character)
            }
        }
    }

    private fun String.slug() = Normalizer.normalize(Parser.unescapeEntities(this, false), Normalizer.Form.NFKD)
        .replace(DIACRITICS, "")
        .lowercase()
        .replace(SLUG_SEPARATOR, "-")
        .trim('-')

    private open class CatalogFilter(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
        val selected: String? get() = options[state].second
    }

    private class StatusFilter :
        CatalogFilter(
            "Estado",
            listOf(
                "Todos" to null,
                "En curso" to "not.in.(Finalizado,Próximamente)",
                "Finalizado" to "eq.Finalizado",
                "Próximo" to "eq.Próximamente",
            ),
        )

    private class SortFilter :
        CatalogFilter(
            "Ordenar",
            listOf("Agregados recientemente" to "created_at.desc", "A–Z" to "title.asc"),
        )

    private class AdultFilter :
        CatalogFilter(
            "Contenido +18",
            listOf("Todos" to null, "Ocultar +18" to "not.ov.$ADULT_GENRES", "Solo +18" to "ov.$ADULT_GENRES"),
        )

    companion object {
        private const val API_URL = "https://kthamteivomlodjtpwzj.supabase.co"
        private const val API_KEY = "sb_publishable_a-98BfNs0TprI-0qAfug8w_a3hmsxHa"
        private const val LIST_FIELDS = "id,title,type,status,genres,cover_url"
        private const val SERIES_FIELDS = "$LIST_FIELDS,alt_title,author,artist,release_year,synopsis,warning_text,series_editorial(profile,volumes)"
        private const val COMIC_TYPES = "not.in.(novela,novel)"
        private const val ADULT_GENRES = """{"NSFW","Maduro (+18)"}"""
        private const val PAGE_SIZE = 24
        private const val REGEX_SPECIAL = """\.^$|?*+()[]{}"""
        private val SERIES_ID = Regex("obra-[0-9a-f-]{36}")
        private val WHITESPACE = Regex("""\s+""")
        private val DIACRITICS = Regex("""\p{M}""")
        private val SLUG_SEPARATOR = Regex("""[^\p{L}\p{N}]+""")
        private val SEARCH_ACCENTS = mapOf(
            'a' to "aáàäâãå",
            'e' to "eéèëê",
            'i' to "iíìïî",
            'o' to "oóòöôõ",
            'u' to "uúùüû",
            'n' to "nñ",
            'c' to "cç",
        )
    }
}
