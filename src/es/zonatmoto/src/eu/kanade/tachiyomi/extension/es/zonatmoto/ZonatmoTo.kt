package eu.kanade.tachiyomi.extension.es.zonatmoto

import eu.kanade.tachiyomi.multisrc.zonatmo.Zonatmo
import keiyoushi.annotation.Source

@Source
abstract class ZonatmoTo : Zonatmo() {
    override val hosts = setOf("zonatmo.to", "otakuteca.net")
}
