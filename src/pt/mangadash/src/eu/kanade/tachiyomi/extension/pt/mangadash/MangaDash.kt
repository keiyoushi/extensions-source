@file:Suppress("SpellCheckingInspection")

package eu.kanade.tachiyomi.extension.pt.mangadash

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.applicationContext
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.File
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

@Suppress("unused")
@Source
abstract class MangaDash :
    KeiSource(),
    ConfigurableSource {
    override val altTitlesHeading = "Títulos alternativos"

    private val preferences by getPreferencesLazy()

    private val cacheDir: File by lazy {
        File(applicationContext.cacheDir, "mangadash_pdf_cache").apply { mkdirs() }
    }

    private val pdfClient by lazy {
        client.newBuilder()
            .readTimeout(3.minutes)
            .connectTimeout(1.minutes)
            .build()
    }

    private val sessionMutex = Mutex()
    private var verifications = 0
    private var logins = 0

    private val pdfInterceptor = Interceptor { chain ->
        val request = chain.request()
        val url = request.url
        if (url.pathSegments.firstOrNull() != "pdf-page") return@Interceptor chain.proceed(request)

        val file = File(cacheDir, url.pathSegments[1])
        if (!file.exists()) throw IOException("PDF do capítulo não encontrado, recarregue o capítulo")
        // Kept while the chapter is being read
        file.setLastModified(Clock.System.now().toEpochMilliseconds())

        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                renderer.openPage(url.pathSegments[2].toInt()).use { page ->
                    // PDF units are 72 DPI
                    val scale = minOf(2.5f, 1500f / page.width)
                    val bitmap = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                    Canvas(bitmap).drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    val buffer = Buffer()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, buffer.outputStream())
                    bitmap.recycle()

                    Response.Builder()
                        .code(200)
                        .protocol(Protocol.HTTP_1_1)
                        .request(request)
                        .message("OK")
                        .body(buffer.asResponseBody("image/jpeg".toMediaType()))
                        .build()
                }
            }
        }
    }

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(pdfInterceptor)

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList(SortFilter(1)))

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.size < 2 || url.pathSegments[0] != "manga") return null
        return getMangaUpdate(SManga(url = "/manga/${url.pathSegments[1]}", title = ""), emptyList(), true, false)
            .manga()
            .apply { initialized = true }
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/api/mangas/list".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("q", query)
            addQueryParameter("sort", filters.firstInstanceOrNull<SortFilter>()?.toUriPart() ?: "recentes")
            addQueryParameter("categoria", filters.firstInstanceOrNull<CategoryFilter>()?.toUriPart() ?: "")
            addQueryParameter("status", filters.firstInstanceOrNull<StatusFilter>()?.toUriPart() ?: "")
            addQueryParameter("ano", filters.firstInstanceOrNull<YearFilter>()?.toUriPart() ?: "")
            addQueryParameter("plus18", if (filters.firstInstanceOrNull<Plus18Filter>()?.state == true) "true" else "")
        }.build()

        val result = client.get(url, Fetch.XHR).parseAs<MangaListDto>()
        return MangasPage(result.items.map { it.toSManga(baseUrl) }, result.hasNext)
    }

    override val supportRelatedMangasBySearch = true

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(mangaDetailsParse(manga.url, document), chapterListParse(document))
    }

    private fun mangaDetailsParse(url: String, document: Document): SManga {
        val title = document.selectFirst(".neon-title")!!.text()
        fun stat(name: String) = document.selectFirst(".stats-row .stat-item[title=\"$name\"] span")?.text()
        return SManga(
            url = url,
            title = title,
            // Without the "../" the site's paths carry, as in the listing
            thumbnailUrl = document.selectFirst(".cover-3d img")?.absUrl("src")?.takeIf { it.isNotEmpty() }?.toHttpUrl()?.toString(),
            author = document.selectFirst(".tag-author")?.text(),
            genres = document.select(".manga-tags a.tag:not(.tag-author)").map { it.text() },
            status = when (stat("Status")?.lowercase()) {
                "em lançamento" -> SManga.Status.ONGOING
                "concluído" -> SManga.Status.COMPLETED
                "em hiato" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            description = MarkdownDescription.Builder()
                .separator()
                .description(document.selectFirst(".manga-description"))
                .build(),
            altTitles = document.selectFirst(".alt-title")?.text()?.split(" | ").orEmpty().filter { it != title },
            rating = SManga.Rating.of(document.selectFirst("#mangaRatingValue")?.text()?.toFloatOrNull()?.takeIf { it > 0 }, max = 5),
            extraInfo = listOf(SManga.ExtraInfo("Ano", stat("Ano de Lançamento"))),
        )
    }

    private fun chapterListParse(document: Document) = document.select("a.chapter-row").map { element ->
        SChapter(
            url = element.attr("href"),
            name = element.selectFirst(".chapter-title-group h4")!!.text(),
            chapterNumber = element.attr("data-chapter-number").toFloatOrNull() ?: -1f,
            dateUpload = dateFormat.tryParseDate(element.selectFirst(".chapter-meta-info:has(.fa-calendar)")?.text(), zone),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = chapterPage(chapterUrl)
        val blocked = document.selectFirst(".adult-content-blocked") != null
        var viewer = document.viewerData()
        if (blocked && !viewer.isUserLoggedIn && logIn()) {
            viewer = chapterPage(chapterUrl).viewerData()
        }

        val pdfUrl = viewer.pdfUrl ?: when {
            !blocked -> return emptyList()
            viewer.isUserLoggedIn -> throw Exception("Capítulo +18: ative \"Conteúdo Adulto (+18)\" em Perfil > Configurações > Preferências pelo WebView")
            else -> throw Exception("Capítulo +18: faça login pelo WebView ou nas configurações da extensão")
        }

        val file = File(cacheDir, "chapter_${viewer.capituloId}.pdf")
        if (!file.exists()) downloadPdf(pdfUrl, viewer.pdfUrlFallback, chapterUrl, file)

        return (0 until file.pageCount()).map { Page(it, imageUrl = "$baseUrl/pdf-page/${file.name}/$it") }
    }

    // The chapter page, after the site's Turnstile check once per session
    private suspend fun chapterPage(url: String): Document {
        val seen = verifications
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst(TURNSTILE_FORM) == null) return document

        return sessionMutex.withLock {
            val current = if (verifications == seen) document else client.get(url, Fetch.DOCUMENT).asJsoup()
            val form = current.selectFirst(TURNSTILE_FORM) ?: return@withLock current
            val widget = form.selectFirst(".cf-turnstile")!!
            val token = getTurnstileToken(url, widget.attr("data-sitekey"), action = widget.attr("data-action"))
            val body = FormBody.Builder()
                .add("csrf_token", form.selectFirst("input[name=csrf_token]")!!.attr("value"))
                .add("cf-turnstile-response", token)
                .build()
            client.post(form.absUrl("action"), Fetch.DOCUMENT.from(url), body).asJsoup()
                .also { verifications++ }
        }
    }

    private suspend fun logIn(): Boolean {
        val username = preferences.getString(PREF_USERNAME, "")!!
        val password = preferences.getString(PREF_PASSWORD, "")!!
        if (username.isEmpty() || password.isEmpty()) return false

        val seen = logins
        return sessionMutex.withLock {
            if (logins != seen) return@withLock true

            val loginUrl = "$baseUrl/auth/login"
            val form = client.get(loginUrl, Fetch.DOCUMENT).asJsoup()
                .selectFirst("form[action=/auth/login]")!!
            val body = FormBody.Builder()
                .add("csrf_token", form.selectFirst("input[name=csrf_token]")!!.attr("value"))
                .add("login", username)
                .add("password", password)
                .build()
            val document = client.post(loginUrl, Fetch.DOCUMENT.from(loginUrl), body).asJsoup()
            // A wrong login stays on the login page with the reason
            if (document.location().toHttpUrl().encodedPath == "/auth/login") {
                throw Exception(document.selectFirst("[role=alert] span")?.text() ?: "Falha no login")
            }
            logins++
            true
        }
    }

    private suspend fun downloadPdf(pdfUrl: String, pdfUrlFallback: String?, chapterUrl: String, file: File) {
        val now = Clock.System.now().toEpochMilliseconds()
        cacheDir.listFiles()?.forEach {
            if (now - it.lastModified() > 1.hours.inWholeMilliseconds) it.delete()
        }

        // Like the site's reader: the fallback host once, on any failure
        try {
            downloadPdf(pdfUrl, chapterUrl, file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            downloadPdf(pdfUrlFallback?.takeIf { it != pdfUrl } ?: throw e, chapterUrl, file)
        }
    }

    private suspend fun downloadPdf(url: String, chapterUrl: String, file: File) {
        val partial = File(cacheDir, "${file.name}.part")
        pdfClient.get(url, Fetch.XHR.from(chapterUrl), NO_STORE).use { pdf ->
            pdf.body.byteStream().use { input ->
                partial.outputStream().use { input.copyTo(it) }
            }
        }
        try {
            partial.pageCount()
        } catch (e: Exception) {
            partial.delete()
            throw e
        }
        partial.renameTo(file)
    }

    private fun File.pageCount() = ParcelFileDescriptor.open(this, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
        PdfRenderer(pfd).use { it.pageCount }
    }

    private fun Document.viewerData() = selectFirst("script#chapterViewerData")?.data()?.parseAs<ChapterDataDto>()
        ?: throw Exception("Dados do capítulo não encontrados")

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/mangas", Fetch.DOCUMENT).asJsoup()
        return FilterDataDto(
            categories = document.select("select#filterCategoria option").map { it.toFilterOption() },
            years = document.select("select#filterAno option").map { it.toFilterOption() },
        ).toJsonElement()
    }

    private fun Element.toFilterOption() = FilterOptionDto(text().replace(OPTION_COUNT_REGEX, ""), attr("value"))

    override fun getFilterList(data: JsonElement?): FilterList {
        val options = data?.parseAs<FilterDataDto>()
        return FilterList(
            listOfNotNull(
                SortFilter(),
                options?.categories?.let(::CategoryFilter),
                StatusFilter(),
                options?.years?.let(::YearFilter),
                Plus18Filter(),
            ),
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = PREF_USERNAME
            title = "Usuário / Email"
            summary = "Usado para ler capítulos +18"
            setDefaultValue("")
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_PASSWORD
            title = "Senha"
            summary = "Usado para ler capítulos +18"
            setDefaultValue("")
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }.also(screen::addPreference)
    }

    companion object {
        private const val PREF_USERNAME = "pref_username"
        private const val PREF_PASSWORD = "pref_password"
        private const val TURNSTILE_FORM = "form#chapter-turnstile-form"
        private val OPTION_COUNT_REGEX = Regex("""\s*\(\d+\)$""")
        private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
        private val zone = ZoneId.of("America/Sao_Paulo")
        private val NO_STORE = CacheControl.Builder().noStore().build()
    }
}
