package eu.kanade.tachiyomi.extension.ja.pdftoshokan

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.decodeHex
import keiyoushi.utils.xor
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import java.io.IOException

internal fun listingUrl(baseUrl: String, path: List<String>, page: Int): HttpUrl = baseUrl.toHttpUrl().newBuilder().apply {
    path.forEach(::addPathSegment)
    if (path.size == 1 && path.first() in RANKING_PATHS) {
        // Rankings submit these fields even when empty; bare URLs are rejected by the site.
        addQueryParameter("text1", "")
        addQueryParameter("text2", "")
        if (page > 1) addQueryParameter("paged", page.toString())
    } else if (page > 1) {
        addPathSegment("page").addPathSegment(page.toString())
    }
}.build()

/**
 * The titles of a listing page. Their links are XOR-encoded with a key from the page's scripts, and the page hides
 * honeypots among them: following one gets the client IP banned.
 */
internal fun Document.parseListing(): List<SManga> {
    if (selectFirst("h1")?.text() == "Access Restricted") throw IOException("サイトがこの接続をブロックしています。ブラウザでアクセス状況をご確認ください")
    val scripts = select("script:not([src])").joinToString("\n") { it.data() }
    // The site shuffles the config's fields, so each is read on its own
    val config = LINK_CONFIG_REGEX.find(scripts)?.groupValues?.get(1)
    val linkKey = config?.let { LINK_KEY_REGEX.find(it) }?.groupValues?.get(1)
    val linkAttr = config?.let { LINK_ATTR_REGEX.find(it) }?.groupValues?.get(1)
    if (linkKey == null || linkAttr == null) throw Exception("作品一覧を読み込めません。サイトの仕様が変更された可能性があります")

    // A honeypot is a collapsed article, or one the scripts single out. Its link only ever gets read here, from the
    // raw HTML: the page hooks getAttribute on it to navigate there.
    val styles = select("style").joinToString("\n") { it.data() }
    val covers = COVER_STYLE_REGEX.findAll(styles).associate { it.groupValues[1] to it.groupValues[2] }
    val hiddenClasses = HIDDEN_CLASS_REGEX.findAll(styles).map { it.groupValues[1] }.toSet() +
        TRAP_CLASS_REGEX.findAll(scripts).map { it.groupValues[1] }
    val trapIds = TRAP_REGEX.findAll(scripts).map { it.groupValues[1] }.toSet() + TRAP_ID

    return select("article").mapNotNull { article ->
        if (article.classNames().any { it in hiddenClasses } || article.hasAttr("hidden") || HIDDEN_STYLE_REGEX.containsMatchIn(article.attr("style"))) return@mapNotNull null
        val link = article.selectFirst(".entry-title a[$linkAttr]") ?: return@mapNotNull null
        val target = link.attr(linkAttr).decodeHex().xor(linkKey.encodeToByteArray()).decodeToString()
        val id = MANGA_ID_REGEX.find(target)?.groupValues?.get(1) ?: return@mapNotNull null
        if (id in trapIds) return@mapNotNull null

        val cover = article.selectFirst(COVER)?.absUrl("src")
            ?: article.select(".entry-content p > *").firstNotNullOfOrNull { covers[it.tagName()] }
        SManga(url = id, title = link.text(), thumbnailUrl = cover)
    }
}

/** Whether the listing page links to the page after [page]. Some listings drop the slash before `page/`. */
internal fun Document.hasPageAfter(page: Int): Boolean = select("a[href]").any {
    val url = it.absUrl("href").toHttpUrlOrNull() ?: return@any false
    url.queryParameter("paged")?.toIntOrNull() == page + 1 ||
        url.pathSegments.takeLast(2).filter(String::isNotEmpty).let { parts -> parts.size == 2 && parts[0] == "page" && parts[1].toIntOrNull() == page + 1 }
}

internal fun Document.parseDetails(id: String) = SManga(url = id, title = selectFirst("h1.entry-title")!!.text()).apply {
    thumbnailUrl = selectFirst(COVER)?.absUrl("src")
        ?: selectFirst("meta[property=og:image]")?.attr("content")
    description = MarkdownDescription.Builder().apply {
        select(".entry-content > p")
            .filter { it.selectFirst("img, select, input") == null }
            .forEach { description(it.text()) }
    }.build()
    genres = select(".cat-links a").map { it.text() }
    // Tags hold the author names; their href is a honeypot, so only the text is used
    author = select(".tags-links a").joinToString { it.text() }.ifBlank { null }
}

/** The volumes of a title page, as its read button's selector names them. */
internal fun Document.volumeLabels(): List<String> = select("select.vi13 option").map { it.text() }.distinct()

/** The title id in a site path, unless it's the honeypot's. */
internal fun mangaIdOf(path: String): String? = MANGA_ID_REGEX.find(path)?.groupValues?.get(1)?.takeIf { it != TRAP_ID }

private const val COVER = ".entry-content img"

private const val TRAP_ID = "4973674"
private val RANKING_PATHS = setOf("popular", "month", "week")

private val LINK_CONFIG_REGEX = Regex("""HES_CONFIG\s*=\s*\{([^}]*)\}""")
private val LINK_KEY_REGEX = Regex("""\bkey\s*:\s*["']([^"']+)["']""")
private val LINK_ATTR_REGEX = Regex("""\brandAttr\s*:\s*["']([^"']+)["']""")
private val COVER_STYLE_REGEX = Regex("""([a-z][a-z0-9]*)\s*\{[^}]*background-image\s*:\s*url\(["']?([^"')]+)["']?\)""", RegexOption.IGNORE_CASE)
private val HIDDEN_CLASS_REGEX = Regex("""\.(category-\d+)\s*\{[^}]*?(?:display\s*:\s*none|opacity\s*:\s*0|(?<![-\w])width\s*:\s*0)""")
private val HIDDEN_STYLE_REGEX = Regex("""(?:display\s*:\s*none|opacity\s*:\s*0(?:[;\s]|$)|(?<![-\w])width\s*:\s*0(?:px)?(?:[;\s]|$))""", RegexOption.IGNORE_CASE)
private val TRAP_CLASS_REGEX = Regex("""querySelector\(\s*["']\.(category-\d+)\s+a["']""")
private val TRAP_REGEX = Regex("""location\.href\s*=\s*['"]/manga/(\d+)""")
private val MANGA_ID_REGEX = Regex("""/manga/(\d+)""")
