plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 7

    deeplink {
        path("/comic/..*")
    }
}
