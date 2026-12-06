plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 10

    deeplink {
        path("/series/comic/..*")
    }
}
