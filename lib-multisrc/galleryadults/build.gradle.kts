plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 12

    deeplink {
        path("/g.*/..*/")
    }
}
