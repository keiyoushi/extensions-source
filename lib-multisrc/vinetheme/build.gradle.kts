plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 13

    deeplink {
        path("/series/comic/..*")
    }
}
