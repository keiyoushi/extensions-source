package eu.kanade.tachiyomi.extension.tr.golgebahcesi

import android.util.Base64
import keiyoushi.lib.ece.Ece
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.decodeHex
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.sha256
import keiyoushi.utils.toJsonString
import keiyoushi.utils.writeIntBigEndian
import keiyoushi.utils.xor
import kotlinx.serialization.json.JsonPrimitive
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import javax.crypto.KeyAgreement
import kotlin.experimental.xor
import kotlin.random.Random

internal class ReaderKey {
    private val keyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    val encoded: String = Ece.publicKeyToRaw(keyPair.public as ECPublicKey).toBase64Url()

    fun contentKey(ek: String, wk: String, iv: String): ByteArray {
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(keyPair.private)
            doPhase(Ece.rawToPublicKey(ek.decodeBase64Url()), true)
            generateSecret()
        }
        val wrapKey = Ece.hkdf(shared, ByteArray(0), "asura-reader-wk-v1".encodeToByteArray(), 32)
        val unwrapped = wk.decodeBase64Url().aesDecrypt(aesGcm(wrapKey, iv.decodeBase64Url()))
        return "asura-ck-v1".hmacSha256(unwrapped.xor("asura-mask-v1".sha256()))
    }
}

internal fun decryptManifest(manifestKey: ByteArray, nonce: ByteArray, data: ByteArray): ByteArray {
    val key = nonce.hmacSha256(manifestKey)
    return data.xorBlocks { block -> (nonce + ByteArray(4).apply { writeIntBigEndian(0, block) }).hmacSha256(key) }
}

internal fun readManifestKey(wasm: ByteArray): ByteArray {
    val blocks = WasmMemory(wasm).run { Array(3) { read(0x100020 + 32 * it, 32) } }
    return ByteArray(32) { g ->
        val mixed = (blocks[0][g].toInt() xor blocks[1][g].toInt()) and 0xff
        val rotated = ((mixed shl (g % 7 + 1)) or (mixed ushr (8 - (g % 7 + 1)))) and 0xff
        ((((blocks[2][g].toInt() and 0xff) xor rotated) + ((g * 27 and 0xff) xor 0xa5)) xor 90).toByte()
    }
}

private class WasmMemory(private val wasm: ByteArray) {
    private var pos = 8
    private val segments = mutableListOf<Triple<Int, Int, Int>>()

    init {
        while (pos < wasm.size) {
            val id = wasm[pos++].toInt()
            val size = leb().toInt()
            val end = pos + size
            if (id == 11) readData()
            pos = end
        }
    }

    private fun readData() {
        repeat(leb().toInt()) {
            val flags = leb().toInt()
            if (flags == 2) leb()
            val offset = if (flags == 1) null else constExpr()
            val length = leb().toInt()
            if (offset != null) segments += Triple(offset, pos, length)
            pos += length
        }
    }

    private fun constExpr(): Int {
        require(wasm[pos++] == 0x41.toByte())
        val value = leb(signed = true).toInt()
        require(wasm[pos++] == 0x0b.toByte())
        return value
    }

    private fun leb(signed: Boolean = false): Long {
        var result = 0L
        var shift = 0
        var byte: Int
        do {
            byte = wasm[pos++].toInt() and 0xff
            result = result or ((byte and 0x7f).toLong() shl shift)
            shift += 7
        } while (byte and 0x80 != 0)
        if (signed && shift < 64 && byte and 0x40 != 0) result = result or (-1L shl shift)
        return result
    }

    fun read(address: Int, length: Int): ByteArray {
        val out = ByteArray(length)
        for ((offset, start, size) in segments) {
            for (i in 0 until length) {
                val index = address + i - offset
                if (index in 0 until size) out[i] = wasm[start + index]
            }
        }
        return out
    }
}

internal fun solveProof(nonce: String, bits: Int): String {
    if (bits <= 0) return ""
    var counter = 0L
    while (ByteBuffer.wrap("$nonce:$counter".sha256()).long.countLeadingZeroBits() < bits) {
        counter++
    }
    return counter.toString()
}

internal class PhoneProfile(
    val screenWidth: Int,
    val screenHeight: Int,
    val pixelRatio: Number,
    val cores: Int,
    val memory: Int,
    val model: String,
    val androidVersion: String,
)

internal val PHONE_PROFILES = listOf(
    PhoneProfile(360, 780, 3, 8, 8, "SM-S911B", "14.0.0"),
    PhoneProfile(384, 832, 2.8125, 8, 8, "SM-S921B", "14.0.0"),
    PhoneProfile(384, 832, 2.8125, 8, 4, "SM-A546B", "14.0.0"),
    PhoneProfile(412, 915, 2.625, 8, 4, "Pixel 6a", "14.0.0"),
    PhoneProfile(360, 800, 2, 8, 4, "SM-A135F", "13.0.0"),
    PhoneProfile(360, 800, 3, 8, 8, "SM-G991B", "14.0.0"),
    PhoneProfile(412, 915, 2.625, 8, 8, "Pixel 7", "14.0.0"),
    PhoneProfile(393, 873, 2.75, 8, 8, "2211133G", "14.0.0"),
    PhoneProfile(393, 873, 2.75, 8, 4, "23021RAAEG", "13.0.0"),
    PhoneProfile(393, 851, 2.75, 8, 8, "23129RAA4G", "14.0.0"),
)

internal fun deviceSignals(nonce: String, userAgent: String, profile: PhoneProfile): String {
    val signals = DeviceSignals(
        version = 1,
        screen = ScreenSignals(
            screenWidth = profile.screenWidth,
            screenHeight = profile.screenHeight,
            availWidth = profile.screenWidth,
            availHeight = profile.screenHeight,
            colorDepth = 24,
            pixelRatio = JsonPrimitive(profile.pixelRatio),
            hardwareConcurrency = profile.cores,
            deviceMemory = profile.memory,
            maxTouchPoints = 5,
            languages = listOf("tr-TR", "tr"),
            timeZone = "Europe/Istanbul",
            locale = "tr-TR",
            calendar = "gregory",
            numberingSystem = "latn",
            hourCycle = "h23",
            firstDayOfWeek = 1,
            numberFormat = "1.234.567,891",
            dateFormat = "06.11.2026",
            systemFontSize = 0,
            systemFontWeight = "",
            mediaQueries = "pc",
            voicesHash = "",
            voiceCount = 0,
            storageQuota = 10.737,
            webglVendor = "",
            webglRenderer = "",
            fonts = emptyList(),
            platform = "Linux aarch64",
            webgpuAdapter = "",
            webgpuFeatures = emptyList(),
            clientHints = ClientHintSignals(platform = "Android", platformVersion = profile.androidVersion, model = profile.model, architecture = "", bitness = "", mobile = true),
        ),
        browser = BrowserSignals(
            userAgent = userAgent,
            vendor = "Google Inc.",
            canvasHash = "",
            webglParamsHash = "",
            webglRenderHash = "",
            webgpuHash = "",
            audioHash = "",
            mathHash = "",
            featuresHash = "",
            pluginsHash = "",
            storage = "11111",
            brave = "",
        ),
        integrity = IntegritySignals(tamperedFunctions = emptyList(), canvasNoise = false, anomaly = false, workerMismatches = emptyList(), webdriver = false, headlessFlags = emptyList(), lowQuota = false),
        buildTime = Random.nextInt(150, 450),
    )
    return signals.toJsonString().encodeToByteArray()
        .xorBlocks { block -> "devid:ks|$nonce|$block".sha256() }
        .toBase64Url()
}

private inline fun ByteArray.xorBlocks(keystream: (Int) -> ByteArray): ByteArray {
    for (offset in indices step 32) {
        val stream = keystream(offset / 32)
        for (i in offset until minOf(offset + 32, size)) {
            this[i] = this[i] xor stream[i - offset]
        }
    }
    return this
}

internal fun String.decodeBase64Url(): ByteArray = Base64.decode(this, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

internal fun ByteArray.toBase64Url(): String = Base64.encodeToString(this, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

internal val INTEGRITY_KEY = "a9852510fd84fd807a522038e8088930a01e1c9d77caf4ccb162bde7f815d948".decodeHex()
