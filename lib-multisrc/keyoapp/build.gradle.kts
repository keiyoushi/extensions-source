plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 29
    deeplink {
        path("/series/..*")
    }
}
