package keiyoushi.utils

import android.content.SharedPreferences
import eu.kanade.tachiyomi.source.online.HttpSource

/**
 * Returns the [SharedPreferences] associated with current source id
 * after running [migration] on it. Replaces reaching into `Injekt` for the preferences.
 *
 * [migration] runs on every call, so it must be idempotent; use it to move or drop old keys.
 * [getPreferencesLazy] runs it once.
 */
inline fun HttpSource.getPreferences(
    migration: SharedPreferences.() -> Unit = { },
): SharedPreferences = getPreferences(id).also(migration)

/**
 * Lazily returns the [SharedPreferences] associated with current source id
 * (see [HttpSource.getPreferences]); [migration] runs once, on first access.
 */
inline fun HttpSource.getPreferencesLazy(
    crossinline migration: SharedPreferences.() -> Unit = { },
) = lazy { getPreferences(migration) }

/**
 * Returns the [SharedPreferences] associated with passed source id
 * (the private `source_<sourceId>` file). For code without an [HttpSource] receiver.
 */
fun getPreferences(sourceId: Long): SharedPreferences = applicationContext.getSharedPreferences("source_$sourceId", 0x0000)
