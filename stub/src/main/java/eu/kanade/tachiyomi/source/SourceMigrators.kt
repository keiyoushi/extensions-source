package eu.kanade.tachiyomi.source

/**
 * The [SourceMigrator]s of an extension, named by its `tachiyomix.migratorClass` metadata. Needs a public
 * constructor without parameters.
 *
 * The app creates it when the extension is installed or updated and when the app starts, runs the migrators entries
 * haven't gone through yet in order of their version and drops them.
 *
 * @since tachiyomix 1.7
 */
@Suppress("Unused")
interface SourceMigrators {
    /**
     * Every migrator the extension ever added, so entries that missed some still go through them.
     * @return The extension's migrators
     */
    operator fun invoke(): List<SourceMigrator>
}
