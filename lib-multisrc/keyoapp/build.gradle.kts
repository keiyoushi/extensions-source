plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 30
    deeplink {
        path("/series/..*")
    }
}
