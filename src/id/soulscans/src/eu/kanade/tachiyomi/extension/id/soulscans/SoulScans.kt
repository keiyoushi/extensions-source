package eu.kanade.tachiyomi.extension.id.soulscans

import eu.kanade.tachiyomi.multisrc.loneseal.LoneSeal
import keiyoushi.annotation.Source

@Source
abstract class SoulScans : LoneSeal() {
    override val includeProjectOnlyFilter = true
    override val apiUrl get() = "$baseUrl/api"
}
