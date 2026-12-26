package eu.kanade.tachiyomi.extension.es.jabrascan

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.string
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class WorkDto(
    @SerialName("obra_id") val id: String,
    private val visible: String? = null,
    @SerialName("nombreobra") private val name: String,
    @SerialName("sinopsis") private val synopsis: JsonElement? = null,
    @SerialName("tipoobra") private val type: String? = null,
    @SerialName("estado") private val status: String? = null,
    @SerialName("autor") private val author: String? = null,
    @SerialName("categoria") private val categories: List<String>? = null,
    @SerialName("nombresAlternativos") private val altNames: List<String> = emptyList(),
    @SerialName("imagen") private val images: List<String> = emptyList(),
    @SerialName("UltimoCapFecha") val lastChapterDate: String? = null,
) {
    val isVisible get() = visible == "si"

    fun matches(query: String) = (altNames + name + listOfNotNull(author)).any { it.contains(query, ignoreCase = true) }

    fun toSManga() = SManga(
        url = id,
        title = name,
        altTitles = altNames,
        thumbnailUrl = images.firstOrNull()?.let { "$IMAGE_URL/${it.substringBeforeLast('.')}-900w.webp" },
        author = author,
        status = when (status?.lowercase()) {
            "activo" -> SManga.Status.ONGOING
            "finalizado" -> SManga.Status.COMPLETED
            "pausado" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = comicTypeLanguage(type),
        description = MarkdownDescription.Builder()
            .description(synopsisText())
            .build(),
        genres = categories.orEmpty().flatMap { it.split(",") }.map { it.trim() }.filter { it.isNotEmpty() },
        extraInfo = listOf(SManga.ExtraInfo("Tipo", type)),
    )

    // The synopsis is a text, or a list whose last item is the text without the XML markup of the first
    private fun synopsisText() = ((synopsis as? JsonArray)?.lastOrNull()?.string ?: synopsis?.stringOrNull)
        ?.removePrefix("<![CDATA[")
        ?.substringBefore("]]>")
        ?.lines()
        ?.joinToString("\n") { it.trim() }
        ?.trim()
}

@Serializable
class ChapterDto(
    @SerialName("Fecha") private val date: String,
    @SerialName("NombreArchivo") private val file: String,
    @SerialName("numCapitulo") val number: String,
    @SerialName("nombreCapitulo") private val name: String,
) {
    val uploadDate get() = DATE_FORMAT.tryParseDate(date)

    val isPdf get() = file.endsWith(".pdf", ignoreCase = true)

    fun toSChapter(workId: String) = SChapter(
        url = "$workId/$number/$file",
        name = "$number: $name",
        number = number.toDoubleOrNull() ?: Double.NaN,
        dateUpload = uploadDate,
    )
}

private const val IMAGE_URL = "https://img.jabrascan.net"

private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.ROOT)
