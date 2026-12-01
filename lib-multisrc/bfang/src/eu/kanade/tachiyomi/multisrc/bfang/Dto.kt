package eu.kanade.tachiyomi.multisrc.bfang

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
class ReaderMediaEntry(
    val pageIndex: Int,
    val storageKey: String,
    val downloadUrl: String,
)

@Serializable
class SealedChannel(
    val version: String,
    val publicKey: String,
    val iv: String,
    val ciphertext: String,
)

@Serializable
class BootstrapResponse(
    val ok: Boolean,
    val chapterId: Long,
    val serverTime: Long,
    val readerInstanceId: String?,
    val sealedCapability: SealedChannel?,
    val sealedInitialPages: SealedChannel?,
    val code: String?,
)

@Serializable
class BootstrapRequest(
    private val readerPublicKey: String,
    private val bootstrapProof: String,
    private val initialPageIndexes: List<Int>,
)

@Serializable
class PageAccessProof(
    val version: String,
    val readerInstanceId: String,
    val issuedAt: Long,
    val sequence: Long,
    val proof: String,
)

@Serializable
class PageAccessRequest(
    val pageIndexes: List<Int>,
    val pageAccessProof: PageAccessProof,
    val readerPublicKey: String,
)

@Serializable
class PageAccessResponse(
    val ok: Boolean,
    val sealedPages: SealedChannel?,
    val code: String?,
)

@Serializable
class ImgxGrant(
    val version: Int?,
    val algorithm: String?,
    val imageId: String?,
    val issuedAt: Long?,
    val expiresAt: Long?,
    val nonce: String?,
    val keyNonce: String?,
    val signature: String?,
    val wrappedDecodeKey: String?,
    val wrappedContentKey: String?,
    val wrappedV4Key: String?,
    val decodeKey: String?,
    val channelKeys: ChannelKeys?,
)

@Serializable
class ChannelKeys(
    val version: String,
    val iv: String,
    val ciphertext: String,
)

@Serializable
class DecryptedChannelKeys(
    val decodeKey: String?,
    val wrappedDecodeKey: String?,
    val wrappedContentKey: String?,
    val wrappedV4Key: String?,
)

@Serializable
class ImgxPageAccess(
    val pageIndex: Int,
    val storageKey: String,
    val downloadUrl: String,
    val grant: ImgxGrant?,
)

class ReaderBootstrapConfig(
    val requestPath: String,
    val chapterId: Long,
    val bootstrapUrl: String,
    val initialIndexes: List<Int>,
)

@Serializable
class ReaderCapability(
    val readerInstanceId: String,
    val chapterId: Long,
    val secret: String,
)

@Serializable
class CommentRequest(
    val content: String,
    val requestId: String,
)

@Serializable
class AuthSession(
    val session: JsonObject?,
)

@Serializable
class ApiError(
    val error: String?,
)
