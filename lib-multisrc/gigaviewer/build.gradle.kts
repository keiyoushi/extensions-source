plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 2

    deeplink {
        path("/episode/..*")
        path("/volume/..*")
    }
}
