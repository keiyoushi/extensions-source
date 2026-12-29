@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.`as`.oakokho

import android.content.SharedPreferences
import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import java.io.IOException

@Source
abstract class Oakokho :
    KeiSource(),
    ConfigurableSource {

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val email: String
        get() = preferences.getString(PREF_EMAIL, "").orEmpty().trim()

    private val password: String
        get() = preferences.getString(PREF_PASSWORD, "").orEmpty()

    private val authLock = Any()

    @Volatile
    private var authGeneration = 0

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)
        .addInterceptor(::authIntercept)

    override fun getHomeUrl(): String = "$baseUrl/browse/"

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = PREF_EMAIL
            title = "Email"
            summary = "Email or username for oakokho.com (optional — used for automatic login)"
            setDefaultValue("")
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_PASSWORD
            title = "Password"
            summary = "Password for oakokho.com"
            setDefaultValue("")
            setOnBindEditTextListener { editText ->
                editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }.also(screen::addPreference)
    }

    private fun authIntercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host.startsWith("auth.")) {
            return chain.proceed(request)
        }

        val genBefore = authGeneration
        val response = chain.proceed(request)
        if (!response.request.url.host.startsWith("auth.")) {
            return response
        }

        val userEmail = email
        val userPassword = password
        if (userEmail.isBlank() || userPassword.isBlank()) {
            return response
        }

        response.close()
        login(chain, genBefore, userEmail, userPassword)
        return chain.proceed(request)
    }

    private fun login(chain: Interceptor.Chain, seenGeneration: Int, userEmail: String, userPassword: String) {
        synchronized(authLock) {
            if (authGeneration != seenGeneration) return

            val loginUrl = LOGIN_URL
            val formDoc = chain.proceed(
                Request.Builder()
                    .url(loginUrl)
                    .headers(headers)
                    .build(),
            ).use { it.asJsoup() }

            val csrfToken = formDoc.selectFirst("input[name=csrf_token]")?.attr("value").orEmpty()
            val redirect = formDoc.selectFirst("input[name=redirect]")?.attr("value").orEmpty()
            if (csrfToken.isBlank()) {
                throw IOException("Could not load Oakokho login form.")
            }

            val body = FormBody.Builder()
                .add("csrf_token", csrfToken)
                .add("redirect", redirect)
                .add("login", userEmail)
                .add("password", userPassword)
                .add("remember_me", "on")
                .build()

            chain.proceed(
                Request.Builder()
                    .url(loginUrl)
                    .headers(headers)
                    .post(body)
                    .build(),
            ).use { resp ->
                if (resp.request.url.host.startsWith("auth.")) {
                    throw IOException("Oakokho login failed. Check your Email and Password in extension settings.")
                }
            }
            authGeneration++
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        FilterSelect("Category", "category", CATEGORIES),
        FilterSelect("Type", "type", TYPES),
        FilterSelect("Sort By", "sort", SORTS),
    )

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchBrowse(
        page = page,
        sort = "popular",
    )

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchBrowse(
        page = page,
        sort = "recent",
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        var category = ""
        var type = ""
        var sort = "recent"

        filters.filterIsInstance<FilterSelect>().forEach { filter ->
            when (filter.param) {
                "category" -> category = filter.selectedValue
                "type" -> type = filter.selectedValue
                "sort" -> sort = filter.selectedValue
            }
        }

        return fetchBrowse(
            page = page,
            query = query.trim(),
            category = category,
            type = type,
            sort = sort,
        )
    }

    private suspend fun fetchBrowse(
        page: Int,
        query: String = "",
        category: String = "",
        type: String = "",
        sort: String = "recent",
    ): MangasPage {
        val url = "$baseUrl/browse/".toHttpUrl().newBuilder()
            .apply {
                if (query.isNotEmpty()) addQueryParameter("q", query)
                if (category.isNotEmpty()) addQueryParameter("category", category)
                if (type.isNotEmpty()) addQueryParameter("type", type)
                if (sort.isNotEmpty()) addQueryParameter("sort", sort)
                if (page > 1) addQueryParameter("page", page.toString())
            }
            .build()
            .toString()

        val doc = client.get(url, headers, Fetch.DOCUMENT).asJsoup()
        return parseBrowse(doc)
    }

    private fun parseBrowse(doc: Document): MangasPage {
        val mangas = doc.select("a.book-card").mapNotNull { card ->
            val href = card.attr("href")
            val code = href.substringAfter("code=", "").substringBefore("&").takeIf(String::isNotBlank)
                ?: return@mapNotNull null

            val title = card.selectFirst("h3")?.text()?.takeIf(String::isNotBlank)
                ?: card.selectFirst(".book-title-en")?.text()?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null

            val author = card.selectFirst(".book-author")?.text()?.takeIf(String::isNotBlank)
            val category = card.selectFirst(".category-badge")?.text()?.takeIf(String::isNotBlank)
            val cover = card.selectFirst(".book-cover img")?.attr("src")?.takeIf(String::isNotBlank)
                ?.let(::resolveUrl)

            SManga(
                url = "/book/?code=$code",
                title = title,
                author = author,
                genres = listOfNotNull(category),
                thumbnailUrl = cover,
            )
        }

        val hasNextPage = doc.select("nav.pagination a.page-btn").any {
            it.text().contains("Next", ignoreCase = true)
        }

        return MangasPage(mangas = mangas, hasNextPage = hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val code = url.queryParameter("code")?.takeIf(String::isNotBlank) ?: return null
        return SManga(url = "/book/?code=$code", title = code)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val response = client.get("$baseUrl${manga.url}", headers, Fetch.DOCUMENT)
        val isLoginRedirect = response.request.url.host.startsWith("auth.")
        val doc = response.asJsoup()

        return SMangaUpdate(
            manga = {
                if (isLoginRedirect) {
                    val desc = listOfNotNull(
                        manga.description,
                        "Log in via WebView or set Email & Password in extension settings to read this book.",
                    ).distinct().joinToString("\n\n")
                    SManga(
                        url = manga.url,
                        title = manga.title,
                        author = manga.author,
                        description = desc,
                        genres = manga.genres,
                        status = SManga.Status.COMPLETED,
                        thumbnailUrl = manga.thumbnailUrl,
                    )
                } else {
                    val title = doc.selectFirst("h1")?.text()?.takeIf(String::isNotBlank) ?: manga.title
                    val description = doc.selectFirst("meta[name=description]")?.attr("content")
                        ?.trim()
                        ?.takeIf(String::isNotEmpty)
                        ?: manga.description
                    SManga(
                        url = manga.url,
                        title = title,
                        author = manga.author,
                        description = description,
                        genres = manga.genres,
                        status = SManga.Status.COMPLETED,
                        thumbnailUrl = manga.thumbnailUrl,
                    )
                }
            },
            chapters = {
                val access = if (isLoginRedirect) {
                    SChapter.ContentAccess.Locked
                } else {
                    SChapter.ContentAccess.Open
                }
                listOf(
                    SChapter(
                        url = manga.url,
                        name = "Read Book",
                        number = 1.0,
                        contentAccess = access,
                    ),
                )
            },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val response = client.get("$baseUrl${chapter.url}", headers, Fetch.DOCUMENT)
        if (response.request.url.host.startsWith("auth.")) {
            throw IOException("Log in via WebView to read this book.")
        }

        val html = response.body.string()
        val pagePaths = PAGE_PATH_REGEX.findAll(html)
            .map { it.value }
            .distinct()
            .toList()

        if (pagePaths.isEmpty()) {
            return emptyList()
        }

        return pagePaths.mapIndexed { index, path ->
            Page(index = index, imageUrl = resolveUrl(path))
        }
    }

    private fun resolveUrl(path: String): String = when {
        path.startsWith("http://") || path.startsWith("https://") -> path
        path.startsWith("//") -> "https:$path"
        path.startsWith("/") -> "$baseUrl$path"
        else -> "$baseUrl/$path"
    }

    companion object {
        private const val PREF_EMAIL = "oakokho_email"
        private const val PREF_PASSWORD = "oakokho_password"
        private const val LOGIN_URL =
            "https://auth.oakokho.com/login/?redirect=https%3A%2F%2Fbooks.oakokho.com%2Fsso%2Fsso-callback.php%3Freturn%3D%252Fbrowse%252F"
        private val PAGE_PATH_REGEX = Regex("""/uploads/books-(?:dynamic|static)/\d+/page_\d+\.(?:png|jpe?g|webp)""")

        private val CATEGORIES = listOf(
            "All Books" to "",
            "শিশু সাহিত্য" to "children-books",
            "লোককথা" to "folk-tales",
            "শিক্ষামূলক" to "educational",
            "অসম আৰু অসমীয়া" to "assam",
            "সাধুকথা" to "story",
            "অনান্য" to "others",
            "কবিতা আৰু পদ্য" to "poetry",
            "সাধাৰণজ্ঞান" to "general-knowledge",
            "কাল্পনিক" to "fiction",
            "ইতিহাস" to "history",
            "বিজ্ঞান আৰু প্ৰযুক্তি" to "science-and-technology",
            "কমিক্‌ছ" to "comics",
            "ভাষা আৰু ব্যাকৰণ" to "language-and-grammar",
        )

        private val TYPES = listOf(
            "All" to "",
            "Dynamic" to "dynamic",
            "Static" to "static",
        )

        private val SORTS = listOf(
            "Recent" to "recent",
            "Popular" to "popular",
            "Title" to "title",
        )
    }
}
