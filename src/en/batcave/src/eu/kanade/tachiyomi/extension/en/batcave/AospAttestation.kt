package eu.kanade.tachiyomi.extension.en.batcave

import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** Builds the handshake attestation_chain: a fresh key-attestation leaf (the app's package and the challenge) under the public AOSP software-attestation root. */
@OptIn(ExperimentalEncodingApi::class)
object AospAttestation {
    fun generate(challenge: String): List<String> {
        require(challenge.matches(CHALLENGE_FORMAT))
        val ownKey = KeyPairGenerator.getInstance("EC").run {
            initialize(ECGenParameterSpec("secp256r1"))
            generateKeyPair()
        }.public.encoded
        var body = TBS_TEMPLATE.copyOf()
        body = replaceOnce(body, OLD_CHALLENGE, challenge.encodeToByteArray())
        body = replaceOnce(body, PUBLIC_INFO_TEMPLATE, ownKey)
        val signingKey = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(sequence(byteArrayOf(0x02, 0x01, 0x00), EC_KEY_ALGORITHM, der(0x04, decode(AOSP_PRIVATE_KEY)))))
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(signingKey)
            update(body)
            sign()
        }
        val certificate = sequence(body, ALGORITHM, bitString(signature))
        return listOf(encode(certificate), AOSP_INTERMEDIATE, AOSP_ROOT)
    }

    private fun replaceOnce(source: ByteArray, old: ByteArray, new: ByteArray): ByteArray {
        require(old.size == new.size)
        val index = source.indices.firstOrNull { start ->
            start + old.size <= source.size && old.indices.all { source[start + it] == old[it] }
        } ?: error("template value missing")
        require(
            source.indices.none { start ->
                start != index && start + old.size <= source.size && old.indices.all { source[start + it] == old[it] }
            },
        )
        return source.copyOf().also { new.copyInto(it, index) }
    }

    private fun decode(value: String) = Base64.decode(value)

    private fun encode(value: ByteArray) = Base64.encode(value)

    private fun sequence(vararg parts: ByteArray) = der(0x30, *parts)

    private fun bitString(value: ByteArray) = der(0x03, byteArrayOf(0) + value)

    private fun der(tag: Int, vararg parts: ByteArray): ByteArray {
        val content = parts.reduce { left, right -> left + right }
        val length = content.size
        val encodedLength = when {
            length < 128 -> byteArrayOf(length.toByte())
            length < 256 -> byteArrayOf(0x81.toByte(), length.toByte())
            else -> byteArrayOf(0x82.toByte(), (length ushr 8).toByte(), length.toByte())
        }
        return byteArrayOf(tag.toByte()) + encodedLength + content
    }

    private val OLD_CHALLENGE = "0123456789abcdef0123456789abcdef".encodeToByteArray()
    private val CHALLENGE_FORMAT = Regex("[0-9a-f]{32}")
    private val EC_KEY_ALGORITHM = byteArrayOf(0x30, 0x13, 0x06, 0x07, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x02, 0x01, 0x06, 0x08, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x03, 0x01, 0x07)
    private val ALGORITHM = byteArrayOf(0x30, 0x0a, 0x06, 0x08, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x04, 0x03, 0x02)
    private val TBS_TEMPLATE = decode("MIICq6ADAgECAgEBMAoGCCqGSM49BAMCMIGgMQswCQYDVQQGEwJVUzETMBEGA1UECAwKQ2FsaWZvcm5pYTEWMBQGA1UEBwwNTW91bnRhaW4gVmlldzEVMBMGA1UECgwMR29vZ2xlLCBJbmMuMRAwDgYDVQQLDAdBbmRyb2lkMTswOQYDVQQDDDJBbmRyb2lkIEtleXN0b3JlIFNvZnR3YXJlIEF0dGVzdGF0aW9uIEludGVybWVkaWF0ZTAeFw03MDAxMDEwMDAwMDBaFw00ODAxMDEwMDAwMDBaMB8xHTAbBgNVBAMTFEFuZHJvaWQgS2V5c3RvcmUgS2V5MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEdirckNjzHYPX9N6aJJ9p0YpI/POynf++KCjQ7nC9FVYKKjPFnStLESZOuvM3sh1dn7DXqu5p3muEPip+LGfh2aOCAVQwggFQMA4GA1UdDwEB/wQEAwIHgDCCATwGCisGAQQB1nkCAREEggEsMIIBKAICASwKAQACAgEsCgEABCAwMTIzNDU2Nzg5YWJjZGVmMDEyMzQ1Njc4OWFiY2RlZgQAMIHxoQUxAwIBAqIDAgEDowQCAgEApQUxAwIBBKoDAgEBv4N3AgUAv4U9CAIGAaLTbjd4v4U+AwIBAL+FQEwwSgQgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABAQAKAQIEIAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAv4VBBQIDAknwv4VCBQIDAxapv4VFQAQ+MDwxFjAUBA9iaXouYmF0Y2F2ZS5hcHACATcxIgQgzdKR1+jpvASmWtyofnN8EgZWwzdx3Rkm/V6WEGq7cRu/hU4GAgQBNNoJv4VPBgIEATTaBTAA")
    private val PUBLIC_INFO_TEMPLATE = decode("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEdirckNjzHYPX9N6aJJ9p0YpI/POynf++KCjQ7nC9FVYKKjPFnStLESZOuvM3sh1dn7DXqu5p3muEPip+LGfh2Q==")
    private val AOSP_PRIVATE_KEY = "MIGTAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBHkwdwIBAQQgfF8TL1woJK/yKHcXqZVZrJDUDj2sp1cTarXnq3ngZpqgCgYIKoZIzj0DAQehRANCAAQ+iAKbmppOV/9s5UDGfsc7z2lMTZMeST6/pnEjSCwAsVb6BHOm8A7ocC6O1qmSo8i0oarW0yXVOjGgzs3SSWKm"
    private val AOSP_INTERMEDIATE = "MIICozCCAkqgAwIBAgIUcSct4Zs9vqkQuONK34YETmESI0cwCgYIKoZIzj0EAwIwgZgxCzAJBgNVBAYTAlVTMRMwEQYDVQQIDApDYWxpZm9ybmlhMRYwFAYDVQQHDA1Nb3VudGFpbiBWaWV3MRUwEwYDVQQKDAxHb29nbGUsIEluYy4xEDAOBgNVBAsMB0FuZHJvaWQxMzAxBgNVBAMMKkFuZHJvaWQgS2V5c3RvcmUgU29mdHdhcmUgQXR0ZXN0YXRpb24gUm9vdDAgFw0yNjAxMDkyMzEwMDRaGA8yMTI1MTIxNjIzMTAwNFowgaAxCzAJBgNVBAYTAlVTMRMwEQYDVQQIDApDYWxpZm9ybmlhMRYwFAYDVQQHDA1Nb3VudGFpbiBWaWV3MRUwEwYDVQQKDAxHb29nbGUsIEluYy4xEDAOBgNVBAsMB0FuZHJvaWQxOzA5BgNVBAMMMkFuZHJvaWQgS2V5c3RvcmUgU29mdHdhcmUgQXR0ZXN0YXRpb24gSW50ZXJtZWRpYXRlMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEPogCm5qaTlf/bOVAxn7HO89pTE2THkk+v6ZxI0gsALFW+gRzpvAO6HAujtapkqPItKGq1tMl1ToxoM7N0klipqNmMGQwHQYDVR0OBBYEFEpRKSESwOs0xzqUy8mnm48uND0MMB8GA1UdIwQYMBaAFFK6xWW+3N3Ua/hPVcGnkr03hqmvMBIGA1UdEwEB/wQIMAYBAf8CAQAwDgYDVR0PAQH/BAQDAgKEMAoGCCqGSM49BAMCA0cAMEQCIDRaLtKxDzAlHWTjf57Qmuzhwaqj9xfWZRP+kQARi7fKAiBUjhiWfUZSMxvMyA0tvmxy/FLlVovH4KR1/7TDW2EZ/A=="
    private val AOSP_ROOT = "MIICmjCCAj+gAwIBAgIUGS46EU+g2PZYvqDG1GOezDRu5PswCgYIKoZIzj0EAwIwgZgxCzAJBgNVBAYTAlVTMRMwEQYDVQQIDApDYWxpZm9ybmlhMRYwFAYDVQQHDA1Nb3VudGFpbiBWaWV3MRUwEwYDVQQKDAxHb29nbGUsIEluYy4xEDAOBgNVBAsMB0FuZHJvaWQxMzAxBgNVBAMMKkFuZHJvaWQgS2V5c3RvcmUgU29mdHdhcmUgQXR0ZXN0YXRpb24gUm9vdDAgFw0yNjAxMDkyMzA3NTVaGA8yMTI1MTIxNjIzMDc1NVowgZgxCzAJBgNVBAYTAlVTMRMwEQYDVQQIDApDYWxpZm9ybmlhMRYwFAYDVQQHDA1Nb3VudGFpbiBWaWV3MRUwEwYDVQQKDAxHb29nbGUsIEluYy4xEDAOBgNVBAsMB0FuZHJvaWQxMzAxBgNVBAMMKkFuZHJvaWQgS2V5c3RvcmUgU29mdHdhcmUgQXR0ZXN0YXRpb24gUm9vdDBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABDKr5PYNnFeEjqPVJK5Qh+YOgk3ZYMomkJco6Q11H/D41aPb5RQo7f9MLUlNjfn0R376Iokpkor6MHXm/YkHo+OjYzBhMB0GA1UdDgQWBBRSusVlvtzd1Gv4T1XBp5K9N4aprzAfBgNVHSMEGDAWgBRSusVlvtzd1Gv4T1XBp5K9N4aprzAPBgNVHRMBAf8EBTADAQH/MA4GA1UdDwEB/wQEAwIChDAKBggqhkjOPQQDAgNJADBGAiEAiXZHP12gJN0CySXW2qc0qOnjfWboc0VuOwXGdY23WmoCIQCFj0eOy20ITBakW+1i9iFWUjlXNvxgco3SVkuQ6ytVCw=="
}
