package eu.kanade.tachiyomi.extension.en.ndli

import android.content.SharedPreferences
import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.pdf.PdfReader
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.md5
import keiyoushi.utils.parseAs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

@Source
abstract class Ndli :
    KeiSource(),
    ConfigurableSource {

    private val preferences: SharedPreferences by getPreferencesLazy()
    private val pageTokens = ConcurrentHashMap<String, String>()
    private val loginMutex = Mutex()

    private val email: String
        get() = preferences.getString(PREF_EMAIL, "").orEmpty().trim()

    private val password: String
        get() = preferences.getString(PREF_PASSWORD, "").orEmpty()

    private val pdfReader = PdfReader(this) { url ->
        client.get(url, headers, Fetch.XHR, NO_STORE)
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)
        .addInterceptor(pdfReader)

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        FilterSelect("Domain", DOMAINS),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = PREF_EMAIL
            title = "Email (optional)"
            summary = "NDLI account email for accessing login-protected documents"
            setDefaultValue("")
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_PASSWORD
            title = "Password (optional)"
            summary = "NDLI account password (hashed with MD5 client-side before sending)"
            setDefaultValue("")
            setOnBindEditTextListener { editText ->
                editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }.also(screen::addPreference)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = searchDomain(
        domain = "ch",
        query = DEFAULT_QUERY,
        page = page,
    )

    override suspend fun getLatestMangaList(page: Int): MangasPage = searchDomain(
        domain = "se",
        query = DEFAULT_QUERY,
        page = page,
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val domain = filters.firstInstanceOrNull<FilterSelect>()?.selectedValue ?: "ch"
        val effectiveQuery = query.trim().ifEmpty { DEFAULT_QUERY }
        return searchDomain(domain = domain, query = effectiveQuery, page = page)
    }

    private suspend fun searchDomain(domain: String, query: String, page: Int): MangasPage {
        val cacheKey = "$domain|$query"
        val requestToken = if (page <= 1) {
            pageTokens.remove(cacheKey)
            null
        } else {
            pageTokens[cacheKey] ?: return MangasPage(emptyList(), hasNextPage = false)
        }

        val requestDto = NdliSearchRequestDto(
            pageToken = requestToken,
            filters = emptyMap(),
            last = null,
            domain = domain,
            template = "list",
            key = query,
        )
        val payload = json.encodeToString(requestDto).toRequestBody(JSON_MEDIA_TYPE)
        val referer = "$baseUrl/${domain}_search?key=${query.replace(" ", "%20")}"
        val reqHeaders = headers.newBuilder()
            .set("X-Requested-With", "XMLHttpRequest")
            .build()

        val response = client.post(
            url = "$baseUrl/ajax/doc-search.php".toHttpUrl(),
            headers = reqHeaders,
            body = payload,
            fetch = Fetch.XHR.from(referer),
        ).parseAs<NdliSearchResponseDto>()

        val mangas = response.docs.mapNotNull { docHtml -> parseSearchCard(docHtml, baseUrl) }
        val nextToken = response.pageToken?.takeIf(String::isNotBlank)
        if (nextToken != null) {
            pageTokens[cacheKey] = nextToken
        } else {
            pageTokens.remove(cacheKey)
        }

        return MangasPage(
            mangas = mangas,
            hasNextPage = nextToken != null && mangas.isNotEmpty(),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val path = url.encodedPath
        if (!DOCUMENT_PATH_REGEX.matches(path)) return null
        val title = path.substringAfterLast('/').replace('_', ' ')
        return SManga(url = path, title = title)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        ensureLoggedInIfConfigured()

        val targetUrl = "$baseUrl${manga.url}".toHttpUrl()
        val response = client.get(targetUrl, headers, Fetch.DOCUMENT)
        val code = response.code
        val body = response.use { it.body.string() }

        val isCaptchaGated = code == 401 || body.contains(CAPTCHA_HOST, ignoreCase = true)
        if (isCaptchaGated) {
            val desc = buildString {
                manga.description?.takeIf(String::isNotBlank)?.let {
                    append(it)
                    append("\n\n")
                }
                append("This NDLI document requires browser verification (captcha.ndl.gov.in). ")
                append("Open it in WebView to complete verification manually and view the resource.")
            }
            return SMangaUpdate(
                manga = {
                    SManga(
                        url = manga.url,
                        title = manga.title,
                        author = manga.author,
                        description = desc,
                        genres = manga.genres,
                        status = SManga.Status.UNKNOWN,
                        thumbnailUrl = manga.thumbnailUrl,
                    )
                },
                chapters = {
                    listOf(
                        SChapter(
                            url = manga.url,
                            name = "Open in WebView (Verification Required)",
                            number = 1.0,
                            contentAccess = SChapter.ContentAccess.Locked,
                        ),
                    )
                },
            )
        }

        if (code !in 200..299) throw HttpException(code)

        val doc = Jsoup.parse(body, baseUrl)
        val pdfUrl = extractPdfUrl(doc)
        val externalUrl = extractExternalUrl(doc)
        val resourceType = classifyResource(manga.author, externalUrl ?: pdfUrl ?: targetUrl.toString())
        val extraDesc = buildList {
            manga.description?.takeIf(String::isNotBlank)?.let(::add)
            add("Resource Type: ${resourceType.label}")
            if (externalUrl != null) add("Source URL: $externalUrl")
            if (pdfUrl != null) add("PDF URL: $pdfUrl")
        }.joinToString("\n\n")

        val chapterUrl = pdfUrl ?: externalUrl ?: manga.url
        val chapterName = when {
            pdfUrl != null -> "Read PDF"
            externalUrl != null -> "External Resource (${resourceType.label})"
            else -> "View Document"
        }

        return SMangaUpdate(
            manga = {
                SManga(
                    url = manga.url,
                    title = doc.selectFirst("h1, h2")?.text()?.takeIf(String::isNotBlank) ?: manga.title,
                    author = manga.author,
                    description = extraDesc,
                    genres = (manga.genres + resourceType.label).distinct(),
                    status = SManga.Status.COMPLETED,
                    thumbnailUrl = manga.thumbnailUrl,
                )
            },
            chapters = {
                listOf(
                    SChapter(
                        url = chapterUrl,
                        name = chapterName,
                        number = 1.0,
                        contentAccess = if (pdfUrl != null) {
                            SChapter.ContentAccess.Open
                        } else {
                            SChapter.ContentAccess.Locked
                        },
                    ),
                )
            },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = chapter.url.toHttpUrlOrNull()
        if (url != null && url.encodedPath.endsWith(".pdf", ignoreCase = true)) {
            return pdfReader.getPageList(url)
        }
        return emptyList()
    }

    private suspend fun ensureLoggedInIfConfigured() {
        val userEmail = email
        val userPassword = password
        if (userEmail.isBlank() || userPassword.isBlank()) return

        loginMutex.withLock {
            val state = client.get("$baseUrl/ajax/session-state.php".toHttpUrl(), headers, Fetch.XHR)
                .parseAs<NdliSessionStateDto>()
            if (state.loggedIn) return

            val md5Pass = userPassword.md5().toHexString()
            val body = FormBody.Builder()
                .add("login_email", userEmail)
                .add("login_pass", md5Pass)
                .add("persist", "")
                .add("referer", "/")
                .build()
            client.post(
                url = "$baseUrl/page-login.php".toHttpUrl(),
                headers = headers,
                body = body,
                fetch = Fetch.XHR,
            ).use { resp ->
                if (!resp.isSuccessful && resp.code !in 300..399) {
                    throw IOException("NDLI login failed with HTTP ${resp.code}")
                }
            }
        }
    }

    private fun extractPdfUrl(doc: org.jsoup.nodes.Document): String? {
        doc.select("a[href$='.pdf'], iframe[src$='.pdf'], embed[src$='.pdf']").forEach { el ->
            val raw = el.absUrl("href").ifBlank { el.absUrl("src") }
            if (raw.startsWith("http")) return raw
        }
        return PDF_URL_REGEX.find(doc.outerHtml())?.value
    }

    private fun extractExternalUrl(doc: org.jsoup.nodes.Document): String? {
        val ndliHost = baseUrl.toHttpUrl().host
        return doc.select("a[href^='http']").firstOrNull { a ->
            val href = a.attr("href")
            val host = href.toHttpUrlOrNull()?.host ?: return@firstOrNull false
            host != ndliHost &&
                !host.contains("google") &&
                !host.contains("facebook") &&
                !host.contains("twitter") &&
                !host.contains("linkedin") &&
                !host.contains("education.gov.in") &&
                !host.contains("iitkgp.ac.in")
        }?.attr("href")
    }

    companion object {
        internal const val DEFAULT_QUERY = "india"
        private const val PREF_EMAIL = "ndli_email"
        private const val PREF_PASSWORD = "ndli_password"
        private const val CAPTCHA_HOST = "captcha.ndl.gov.in"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val NO_STORE = CacheControl.Builder().noStore().build()
        private val DOCUMENT_PATH_REGEX = Regex("""^/[a-z]{2}_document/.+""")
        private val PDF_URL_REGEX = Regex("""https?://[^"'\s<>]+\.pdf(?:\?[^"'\s<>]*)?""", RegexOption.IGNORE_CASE)
        private val json = Json { ignoreUnknownKeys = true }

        internal val DOMAINS = listOf(
            "Cultural Archives" to "ch",
            "School Education" to "se",
            "Higher Education" to "he",
            "Research" to "re",
            "Newspaper Archives" to "nw",
            "Career Development" to "cd",
            "Judicial Resources" to "lw",
            "Patents & Standards" to "pt",
            "Public Administration" to "pa",
            "Specially-abled Learners" to "sa",
        )

        internal fun parseSearchCard(cardHtml: String, baseUrl: String): SManga? {
            val doc = Jsoup.parseBodyFragment(cardHtml, baseUrl)
            val titleLink = doc.selectFirst("a.card-title") ?: return null
            val title = titleLink.text().takeIf(String::isNotBlank) ?: return null
            val rawHref = titleLink.attr("href").takeIf(String::isNotBlank) ?: return null
            val path = rawHref.toHttpUrlOrNull()?.let { url ->
                val query = url.query?.let { "?$it" }.orEmpty()
                "${url.encodedPath}$query"
            } ?: rawHref

            val thumbnail = doc.selectFirst("img")?.attr("src")
                ?.takeIf(String::isNotBlank)
                ?.let { src -> resolveThumbnailUrl(src, baseUrl) }

            val provider = doc.selectFirst("strong:contains(Content Provider)")
                ?.parent()
                ?.selectFirst("span")
                ?.text()
                ?.takeIf(String::isNotBlank)

            val contentType = doc.selectFirst("img.icon-type")?.attr("title")?.takeIf(String::isNotBlank)
            val accessRight = doc.selectFirst("img.icon-accessRights")?.attr("title")?.takeIf(String::isNotBlank)
            val snippet = doc.selectFirst("p.card-text")?.text()?.takeIf(String::isNotBlank)

            val desc = buildList {
                snippet?.let(::add)
                provider?.let { add("Provider: $it") }
                contentType?.let { add("Type: $it") }
                accessRight?.let { add("Access: $it") }
            }.joinToString("\n")

            val genres = listOfNotNull(contentType, accessRight)

            return SManga(
                url = path,
                title = title,
                author = provider,
                description = desc.ifBlank { null },
                genres = genres,
                thumbnailUrl = thumbnail,
            )
        }

        internal fun resolveThumbnailUrl(src: String, baseUrl: String): String = when {
            src.startsWith("https://") || src.startsWith("http://") -> src
            src.startsWith("//") -> "https:$src"
            src.startsWith("/") -> "$baseUrl$src"
            else -> "$baseUrl/$src"
        }

        internal fun classifyResource(provider: String?, url: String): NdliResourceType {
            val lowerUrl = url.lowercase()
            val lowerProvider = provider.orEmpty().lowercase()
            val pathEndsWithPdf = url.toHttpUrlOrNull()?.encodedPath?.endsWith(".pdf", ignoreCase = true) == true
            return when {
                "archive.org" in lowerUrl || "internet archive" in lowerProvider -> NdliResourceType.ARCHIVE_ORG
                "youtube.com" in lowerUrl || "youtu.be" in lowerUrl -> NdliResourceType.YOUTUBE
                "swayam" in lowerUrl || "swayam" in lowerProvider -> NdliResourceType.SWAYAM
                "springer" in lowerUrl || "springer" in lowerProvider -> NdliResourceType.SPRINGER
                pathEndsWithPdf -> NdliResourceType.EXTERNAL_PDF
                "dspace" in lowerUrl || "bitstream" in lowerUrl || "handle" in lowerUrl -> {
                    NdliResourceType.INSTITUTIONAL_REPOSITORY
                }
                "ndl.iitkgp.ac.in" in lowerUrl || lowerUrl.startsWith("/") -> NdliResourceType.NDLI_HOSTED
                else -> NdliResourceType.UNKNOWN
            }
        }
    }
}
