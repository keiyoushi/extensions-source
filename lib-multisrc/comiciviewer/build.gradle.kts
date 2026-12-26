plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 4

    deeplink {
        path("/series/..*")
        path("/episodes/..*")
        // Rimacomi Plus: /<magazine>/series/<id>
        path("/..*/series/..*")
        path("/..*/episodes/..*")
    }
}
