package eu.kanade.tachiyomi.extension.en.madaradex

import kotlinx.serialization.Serializable

@Serializable
class ProtectionConfig(
    val refreshUrl: String,
    val imagePrefix: String,
    val siteKey: String,
    val action: String,
)

@Serializable
class AccessResponse(
    val success: Boolean,
    val data: AccessData?,
)

@Serializable
class AccessData(
    val verificationRequired: Boolean = false,
    val challenge: String?,
    val grant: String?,
    val serverTime: Long?,
    val expiresAt: Long?,
    val pages: List<List<String>>?,
    val cipher: CipherData?,
)

@Serializable
class CipherData(
    val revision: String,
    val revisionProof: String,
    val tickets: List<String>,
)
