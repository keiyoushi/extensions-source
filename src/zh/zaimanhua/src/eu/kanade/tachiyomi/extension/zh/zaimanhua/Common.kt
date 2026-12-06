package eu.kanade.tachiyomi.extension.zh.zaimanhua

import keiyoushi.source.model.SManga
import okhttp3.ResponseBody
import java.util.zip.GZIPInputStream

fun ResponseBody.stringCompat(contentEncoding: String?): String = if (contentEncoding == "gzip") {
    GZIPInputStream(byteStream()).bufferedReader().use { it.readText() }
} else {
    string()
}

fun parseStatus(status: String): SManga.Status = when (status) {
    "连载中" -> SManga.Status.ONGOING
    "已完结" -> SManga.Status.COMPLETED
    else -> SManga.Status.UNKNOWN
}

private val chapterNameRegex = Regex("""(?:连载版?)?(\d[.\d]*)([话卷])?""")

fun String.formatChapterName(): String {
    val match = chapterNameRegex.matchEntire(this) ?: return this
    val (number, optionalType) = match.destructured
    val type = optionalType.ifEmpty { "话" }
    return "第$number$type"
}

fun String.formatList() = replace("/", ", ")
