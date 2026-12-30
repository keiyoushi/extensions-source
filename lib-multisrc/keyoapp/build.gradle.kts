plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 32
    deeplink {
        path("/series/..*")
    }
}
