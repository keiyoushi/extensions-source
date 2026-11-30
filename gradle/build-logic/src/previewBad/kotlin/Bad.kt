@file:Suppress("unused")

package bad

import eu.kanade.tachiyomi.bad.BadInfo
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource

class UsesRequired {
    fun f(): Any = BadInfo.getRequired()
}

class UsesAccess {
    fun f(): Any = BadInfo.getAccess()
}

class UsesMode {
    fun f(): Any = BadInfo.getMode()
}

abstract class SuperRatings : HttpSource() {
    override fun ratings(): List<SManga.Rating> = super.ratings()
}

/** Overrides a member whose descriptor names a preview type, but no \$Preview subclass bridges it. */
abstract class OwnRating : HttpSource() {
    override fun pageRating(page: Int): SManga.Rating? = null
}
