package keiyoushi.source

import keiyoushi.source.model.SManga

/**
 * A change to the source's stored manga, for [KeiSource.getMigrationList]: the app runs it once, on apps that have
 * migrations (tachiyomix 1.7's `Migration`, a preview API member; CONTRIBUTING.md, "Preview API").
 *
 * @property version the source version that needs this migration.
 */
interface Migration {
    val version: Int

    /** Returns each of [mangas]'s stored url with its replacement, `null` to leave it as it is. */
    suspend fun migrate(mangas: List<SManga>): List<Pair<String, SManga?>>
}
