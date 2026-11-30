@file:Suppress("unused")

package eu.kanade.tachiyomi.bad

import eu.kanade.tachiyomi.annotations.PreviewApi
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.Thumb

/** Members without an absent value: calling them fails the build. */
object BadInfo {
    @PreviewApi("t")
    fun getRequired(): Thumb = Thumb(null)

    @PreviewApi("t")
    fun getMode(): SManga.ContentRating = SManga.ContentRating.SAFE

    @PreviewApi("t", absent = "Nope")
    fun getAccess(): SManga.Access = SManga.Access.Open
}
