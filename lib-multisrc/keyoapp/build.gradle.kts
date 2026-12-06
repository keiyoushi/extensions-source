plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 28
    deeplink {
        path("/series/..*")
    }
}
