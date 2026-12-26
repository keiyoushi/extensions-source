plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 4

    deeplink {
        path("/series/..*")
        path("/episodes/..*")
        // Some sites put the magazine first
        path("/..*/series/..*")
        path("/..*/episodes/..*")
    }
}
