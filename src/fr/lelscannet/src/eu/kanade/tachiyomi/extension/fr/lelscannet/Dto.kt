package eu.kanade.tachiyomi.extension.fr.lelscannet

import keiyoushi.source.model.SManga
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl

@Serializable
class CatalogueDto(val mangas: List<MangaDto>)

@Serializable
class MangaDto(
    private val url: String,
    val name: String,
    private val cover: String?,
    val date: Long,
) {
    fun toSManga(baseUrl: HttpUrl) = SManga(
        url = url.trim('/'),
        title = name,
        thumbnailUrl = cover?.let { baseUrl.resolve(it)!!.toString() },
    )
}

@Serializable
class ReaderDto(val pages: List<PageDto>)

@Serializable
class PageDto(val src: String)
