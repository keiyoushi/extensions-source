package eu.kanade.tachiyomi.extension.pt.mangotoons

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class MangaListDto(
    private val pagina: Int,
    @SerialName("total_paginas") private val totalPaginas: Int,
    private val obras: List<MangaDto>,
) {
    fun toMangasPage(baseUrl: String) = MangasPage(obras.map { it.toSManga(baseUrl) }, pagina < totalPaginas)
}

@Serializable
class MangaDto(
    private val id: Int,
    private val nome: String,
    private val descricao: String? = null,
    private val imagem: String? = null,
    private val status: String? = null,
    private val tags: List<String> = emptyList(),
    private val capitulos: List<ChapterDto> = emptyList(),
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        title = nome
        url = "/obra/$id"
        // most covers are absolute CDN URLs, a few are paths on the site
        thumbnailUrl = imagem?.let { if (it.startsWith("/")) "$baseUrl$it" else it }
        description = descricao?.takeIf { it.isNotBlank() }
        genre = tags.joinToString().takeIf { it.isNotEmpty() }
        status = parseStatus(this@MangaDto.status)
    }

    fun chapterList() = capitulos
        .map { it.toSChapter(id) }
        .sortedByDescending { it.chapterNumber }
}

@Serializable
class ChapterDto(
    private val numero: String,
    @SerialName("published_at") private val publishedAt: String? = null,
) {
    fun toSChapter(mangaId: Int) = SChapter.create().apply {
        // same number format as the old API, so chapters already in the library keep their URL
        val parsed = numero.toFloatOrNull()
        val number = parsed?.toString()?.removeSuffix(".0") ?: numero
        name = "Capitulo $number"
        chapterNumber = parsed ?: -1f
        url = "/obra/$mangaId/capitulo/$number"
        // published_at is null for many chapters
        dateUpload = Instant.tryParse(publishedAt)
    }
}

@Serializable
class ManifestDto(
    private val pages: List<PageDto>,
) {
    fun toPageList() = pages
        .sortedBy { it.index }
        // some works send absolute CDN URLs, others only the path on the CDN
        .map { Page(it.index, imageUrl = if (it.url.startsWith("/")) "$CDN_URL${it.url}" else it.url) }
}

private const val CDN_URL = "https://cdn.mangotoons.com"

@Serializable
class PageDto(
    val index: Int,
    val url: String,
)

private fun parseStatus(status: String?) = when (status?.trim()?.lowercase()) {
    "em andamento", "lançando", "ativo" -> SManga.Status.ONGOING
    "concluído", "finalizado" -> SManga.Status.COMPLETED
    "hiato", "pausado" -> SManga.Status.ON_HIATUS
    "cancelado" -> SManga.Status.CANCELLED
    else -> SManga.Status.UNKNOWN
}
