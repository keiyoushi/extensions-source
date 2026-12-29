package eu.kanade.tachiyomi.extension.tr.kairatoon

import eu.kanade.tachiyomi.multisrc.kairatoon.Kairatoon
import keiyoushi.annotation.Source

@Source
abstract class Kairatoon : Kairatoon() {

    // The site moved from kairatoon.com, which redirects here
    override val linkHosts get() = super.linkHosts + "kairatoon.com"
}
