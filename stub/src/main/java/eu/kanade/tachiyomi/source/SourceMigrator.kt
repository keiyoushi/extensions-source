package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.source.model.SManga

/**
 * A step that moves library entries into the extension's source with [sourceId], such as the entries of the
 * per-language sources a [SourceFactory] used to create before they became one source.
 *
 * The app remembers the highest [version] each entry went through. It offers an entry to every migrator with a
 * higher version, one at a time in ascending order, so a migrator sees entries already moved by the earlier ones.
 * Entries restored from a backup are offered again, so a migrator should return `null` for an entry that is
 * already in its current shape.
 *
 * A published migrator must never change: entries that already went through it don't go through it again, so they
 * would keep the old result. Correct or extend it with a new migrator of a higher [version] instead.
 *
 * @since tachiyomix 1.7
 * @see SourceMigrators
 */
interface SourceMigrator {

    /** Starts at 1 and increases with every migrator the extension adds, across all of its sources. */
    val version: Int

    /** Id of the extension's source the entries move into. Its own entries are always offered. */
    val sourceId: Long

    /**
     * Ids of other sources whose library entries this migrator moves into the source with [sourceId], such as the
     * per-language sources a [SourceFactory] used to create. Sources of other installed extensions aren't allowed.
     */
    val fromSourceIds: Set<Long> get() = emptySet()

    /**
     * Resolves [entries] to what they are in the source with [sourceId].
     *
     * Entries that resolve to the same [SManga.url], or to one already in the library, are merged into one
     * entry: chapters read in any of them stay read, and categories and trackers are combined.
     *
     * @param entries the entries to migrate.
     * @return for each entry, in the same order, the [SManga] it becomes, or `null` to leave it as it is.
     */
    suspend fun migrate(entries: List<Entry>): List<SManga?>

    /**
     * Library entry offered to [migrate].
     *
     * @property sourceId Id of the source the entry belongs to, the migrator's source or one of [fromSourceIds].
     * @property manga The entry.
     */
    class Entry(val sourceId: Long, val manga: SManga)
}
