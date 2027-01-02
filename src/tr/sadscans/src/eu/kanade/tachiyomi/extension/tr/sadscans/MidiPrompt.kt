package eu.kanade.tachiyomi.extension.tr.sadscans

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Process
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.IOException

private val address = LocalSocketAddress("webview_devtools_remote_${Process.myPid()}")

// Read once, before this file changes it: a development version of the app has WebView debugging on, and keeps it
private val wasDebugging by lazy {
    try {
        LocalSocket().use { it.connect(address) }
        true
    } catch (_: IOException) {
        false
    }
}

/** Runs [block] while the app's WebViews answer "prompt" to [origin] for MIDI. One at a time. */
internal suspend fun <T> withMidiPrompt(origin: String, block: suspend () -> T): T {
    val connection = connect(origin)
    try {
        return block()
    } finally {
        withContext(NonCancellable) { disconnect(connection) }
    }
}

// WebView debugging is on for the whole app meanwhile, so it is turned off as soon as nothing needs it
private suspend fun connect(origin: String): LocalSocket = withContext(Dispatchers.IO) {
    val socket = LocalSocket()
    try {
        setDebugging(true)
        socket.connect()
        socket.soTimeout = ANSWER_TIMEOUT
        socket.setMidiPrompt(origin)
        socket
    } catch (e: Throwable) {
        withContext(NonCancellable) { disconnect(socket) }
        throw e
    }
}

private suspend fun disconnect(socket: LocalSocket) {
    runCatching { socket.close() }
    setDebugging(false)
}

private suspend fun setDebugging(enabled: Boolean) {
    if (!wasDebugging) withContext(Dispatchers.Main) { WebView.setWebContentsDebuggingEnabled(enabled) }
}

// The socket opens a moment after debugging is turned on
private suspend fun LocalSocket.connect() {
    repeat(CONNECT_ATTEMPTS) {
        try {
            return connect(address)
        } catch (_: IOException) {
            delay(CONNECT_INTERVAL)
        }
    }
    throw IOException("Could not connect to the app's WebView")
}

private fun LocalSocket.setMidiPrompt(origin: String) {
    val input = DataInputStream(inputStream)
    outputStream.write(HANDSHAKE.encodeToByteArray())
    val head = buildString {
        while (!endsWith("\r\n\r\n")) append(input.readUnsignedByte().toChar())
    }
    if (" 101 " !in head) throw IOException(head.lineSequence().first())

    val command = """{"id":1,"method":"Browser.setPermission","params":{"origin":"$origin","permission":{"name":"midi"},"setting":"prompt"}}""".encodeToByteArray()
    // A text frame with a two-byte length and an empty mask
    outputStream.write(byteArrayOf(0x81.toByte(), 0xFE.toByte(), (command.size shr 8).toByte(), command.size.toByte(), 0, 0, 0, 0) + command)
    input.readUnsignedByte()
    val answer = ByteArray(input.readUnsignedByte()).also(input::readFully).decodeToString()
    if ("error" in answer) throw IOException(answer)
}

private const val HANDSHAKE = "GET /devtools/browser HTTP/1.1\r\nHost: localhost\r\nConnection: Upgrade\r\nUpgrade: websocket\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: AAAAAAAAAAAAAAAAAAAAAA==\r\n\r\n"

private const val CONNECT_ATTEMPTS = 30

private const val CONNECT_INTERVAL = 100L

private const val ANSWER_TIMEOUT = 5000
