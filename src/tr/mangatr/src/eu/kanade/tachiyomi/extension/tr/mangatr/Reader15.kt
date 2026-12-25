package eu.kanade.tachiyomi.extension.tr.mangatr

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import kotlin.time.Clock

/** The masked exchange that fills the series lists. */
class Reader15(private val ticket: String, private val sid: String) {

    fun cardsBody(): RequestBody {
        val timestamp = Clock.System.now().epochSeconds
        val bytes = Buffer().apply {
            writeByte(CARDS_MESSAGE)
            writeIntLe(timestamp.toInt())
            writeIntLe(fnv1a("$ticket:0:15:$timestamp$LIST_SUFFIX"))
            writeShortString(ticket)
            writeShortString(sid)
        }.readByteArray()
        for (i in 1 until bytes.size) bytes[i] = (bytes[i].toInt() xor (REQUEST_MASK + i)).toByte()
        return bytes.toRequestBody(OCTET_STREAM)
    }

    fun decodeCards(body: ByteArray): String = ByteArray(body.size) { i ->
        val mask = ticket[i % ticket.length].code xor (i * RESPONSE_STEP + RESPONSE_OFFSET)
        (body[i].toInt() xor mask).toByte()
    }.decodeToString()

    private fun Buffer.writeShortString(text: String) {
        writeByte(text.length)
        writeUtf8(text)
    }

    private fun fnv1a(text: String): Int {
        var hash = 0x811C9DC5.toInt()
        text.encodeToByteArray().forEach { hash = (hash xor (it.toInt() and 0xFF)) * 0x01000193 }
        return hash
    }

    companion object {
        private const val CARDS_MESSAGE = 0xC6
        private const val REQUEST_MASK = 0x53
        private const val RESPONSE_STEP = 13
        private const val RESPONSE_OFFSET = 0x5B
        private const val LIST_SUFFIX = ":MangaTR_CL15_2026!"
        private val OCTET_STREAM = "application/octet-stream".toMediaType()
    }
}
