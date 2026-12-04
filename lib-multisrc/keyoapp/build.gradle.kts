plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 28
    libVersion = "1.6"
    deeplink {
        path("/series/..*")
    }
}
