package keiyoushi.source

import keiyoushi.source.model.SManga
import keiyoushi.source.model.toCore
import keiyoushi.source.model.toLib
import eu.kanade.tachiyomi.source.SourceMigrator as LibSourceMigrator
import eu.kanade.tachiyomi.source.model.SManga as LibSManga

/**
 * Moves library entries into the source with [sourceId], from its own old URLs or from the sources in
 * [fromSourceIds]. Return it from the `SourceMigrators` class named by `migratorClass` in `build.gradle.kts`.
 *
 * Never change a published migrator, as entries that went through it don't go through it again: add one with a higher
 * [version] instead. Apps without tachiyomix 1.7 ignore migrators.
 */
abstract class SourceMigrator : LibSourceMigrator {

    /**
     * Returns the manga each of [entries] becomes, in the same order, or `null` to leave an entry as it is, such as one
     * already in its current shape. Entries that become the same manga are merged.
     */
    abstract suspend fun migrateEntries(entries: List<Entry>): List<SManga?>

    final override suspend fun migrate(entries: List<LibSourceMigrator.Entry>): List<LibSManga?> = migrateEntries(entries.map { Entry(it.sourceId, it.manga.toCore()) }).map { it?.toLib() }

    /** A library entry of the source with [sourceId]. */
    class Entry(val sourceId: Long, val manga: SManga)
}
