package eu.kanade.tachiyomi.extension.tr.mangatr

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import kotlin.time.Clock

class Reader15(private val ticket: String, private val sid: String) {

    fun cardsBody(): RequestBody = request(Message.CARDS) { timestamp ->
        writeIntLe(fnv1a("$ticket:0:15:$timestamp$LIST_SUFFIX"))
    }

    fun chaptersBody(offset: Int): RequestBody = request(Message.CHAPTERS) { timestamp ->
        writeIntLe(fnv1a("$ticket:$offset:1:$timestamp$LIST_SUFFIX"))
        writeIntLe(offset)
        writeShortLe(1)
    }

    fun panelBody(): RequestBody = request(Message.PANELS) { timestamp ->
        writeIntLe(fnv1a("$ticket:$timestamp$PANEL_SUFFIX"))
    }

    fun decodeCards(body: ByteArray) = response(Message.CARDS, body).decodeToString()

    fun decodeChapters(body: ByteArray) = response(Message.CHAPTERS, body).decodeToString()

    fun decodePanels(body: ByteArray): List<Panel> {
        val buffer = Buffer().write(response(Message.PANELS, body))
        return List(buffer.readUByte()) {
            Panel(
                index = buffer.readUShortLe(),
                cuts = List(3) { buffer.readUShortLe() },
                meta = buffer.readUShortLe(),
                key = buffer.readIntLe(),
                url = buffer.readUtf8(buffer.readUShortLe().toLong()),
            )
        }
    }

    private fun request(message: Message, fields: Buffer.(timestamp: Long) -> Unit): RequestBody {
        val timestamp = Clock.System.now().epochSeconds
        val bytes = Buffer().apply {
            writeByte(message.type)
            writeIntLe(timestamp.toInt())
            fields(timestamp)
            writeShortString(ticket)
            writeShortString(sid)
        }.readByteArray()
        for (i in 1 until bytes.size) bytes[i] = (bytes[i].toInt() xor (message.requestMask + i)).toByte()
        return bytes.toRequestBody(OCTET_STREAM)
    }

    private fun response(message: Message, body: ByteArray) = ByteArray(body.size) { i ->
        val mask = ticket[i % ticket.length].code xor (i * message.responseStep + message.responseOffset)
        (body[i].toInt() xor mask).toByte()
    }

    private fun Buffer.writeShortString(text: String) {
        writeByte(text.length)
        writeUtf8(text)
    }

    private fun Buffer.readUByte() = readByte().toInt() and 0xFF

    private fun Buffer.readUShortLe() = readShortLe().toInt() and 0xFFFF

    private enum class Message(val type: Int, val requestMask: Int, val responseStep: Int, val responseOffset: Int) {
        CARDS(type = 0xC6, requestMask = 0x53, responseStep = 13, responseOffset = 0x5B),
        CHAPTERS(type = 0xC5, requestMask = 0x6D, responseStep = 11, responseOffset = 0x3D),
        PANELS(type = 0x15, requestMask = 0x7A, responseStep = 7, responseOffset = 0),
    }

    class Panel(val index: Int, val cuts: List<Int>, val meta: Int, val key: Int, val url: String)

    companion object {
        private const val LIST_SUFFIX = ":MangaTR_CL15_2026!"
        private const val PANEL_SUFFIX = ":MangaTR_Wasm_Shield15_2026!"
        private const val IMAGE_SALT = 0xA515C3F1.toInt()
        private val OCTET_STREAM = "application/octet-stream".toMediaType()

        fun fnv1a(text: String): Int {
            var hash = 0x811C9DC5.toInt()
            text.encodeToByteArray().forEach { hash = (hash xor (it.toInt() and 0xFF)) * 0x01000193 }
            return hash
        }

        fun imageSeed(index: Int, key: Int, ticket: String) = key xor fnv1a("$index:$ticket:k15") xor IMAGE_SALT
    }
}
