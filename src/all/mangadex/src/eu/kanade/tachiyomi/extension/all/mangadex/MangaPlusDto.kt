package eu.kanade.tachiyomi.extension.all.mangadex

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

// Minimal subset of Keiyoushi's MangaPlus DTOs (src/all/mangaplus), only what
// reading a viewer chapter needs. Used for MangaDex chapters that are
// external MANGA Plus links.
@Serializable
class MpResponse(
    @ProtoNumber(1) val success: MpSuccess? = null,
    @ProtoNumber(2) val error: MpError? = null,
)

@Serializable
class MpError(
    @ProtoNumber(2) val englishPopup: MpPopup? = null,
)

@Serializable
class MpPopup(
    @ProtoNumber(1) val subject: String = "",
    @ProtoNumber(2) val body: String = "",
)

@Serializable
class MpSuccess(
    @ProtoNumber(10) val mangaViewer: MpViewer? = null,
)

@Serializable
class MpViewer(
    @ProtoNumber(1) val pages: List<MpPage> = emptyList(),
    @ProtoNumber(19) val viewToken: String? = null,
)

@Serializable
class MpPage(
    @ProtoNumber(1) val mangaPage: MpInnerPage? = null,
)

@Serializable
class MpInnerPage(
    @ProtoNumber(1) val imageUrl: String,
    @ProtoNumber(5) val encryptionKey: String? = null,
)
