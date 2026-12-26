package eu.kanade.tachiyomi.extension.ja.bookwalkerjp

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

const val DOMAIN = "bookwalker.jp"
private const val RIMG_URL = "https://rimg.$DOMAIN"
private const val C_URL = "https://c.$DOMAIN"

internal fun String.toBrowserViewerUrl(bookId: String): String {
    if (!startsWith("bookwalker3:")) return this
    // Purchased books can link to the native app; let the browser entry point check the same book's session.
    return "https://viewer.$DOMAIN/browserWebApi/03/view".toHttpUrl().newBuilder()
        .addQueryParameter("cid", bookId)
        .build()
        .toString()
}

internal fun String?.getHiResCoverFromLegacyUrl(): String? {
    if (this.isNullOrEmpty()) return null
    val segments = this.toHttpUrlOrNull()?.pathSegments ?: return this
    val fileName = segments.last()
    val extension = fileName.substringAfterLast('.')
    val coverId = when {
        this.startsWith(RIMG_URL) -> segments.first().reversed().toLongOrNull() ?: return this
        fileName.startsWith("thumbnailImage_") -> fileName.substringAfter("thumbnailImage_").substringBefore('.').toLongOrNull() ?: return this
        else -> return this
    }
    return "$C_URL/coverImage_${coverId - 1}.$extension#$this"
}
