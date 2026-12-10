plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 31
    deeplink {
        path("/series/..*")
    }
}
