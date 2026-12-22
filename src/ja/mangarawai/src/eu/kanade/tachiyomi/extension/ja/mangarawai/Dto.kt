package eu.kanade.tachiyomi.extension.ja.mangarawai

import keiyoushi.source.model.Page
import keiyoushi.utils.decodeHex
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class PageListRequest(
    @SerialName("m") private val mangaId: Int,
    @SerialName("n") private val chapterNumber: Double,
)

@Serializable
class PageListDto(
    @SerialName("c") private val tiles: String,
    @SerialName("d") private val imageServer: String,
    @SerialName("e") private val paths: List<String>,
) {
    fun toPages(host: String, mangaId: Int, chapterNumber: Double): List<Page> {
        val key = host.fold(0) { key, char -> key xor char.code }
        val server = imageServer.decode(key)
        val tiles = tiles.decode(key)
        return paths.mapIndexed { index, path ->
            Page(index, imageUrl = "$server$path#$mangaId|$chapterNumber|$index|$tiles")
        }
    }

    private fun String.decode(key: Int) = decodeHex().joinToString("") { (it.toInt() xor key).toChar().toString() }
}
