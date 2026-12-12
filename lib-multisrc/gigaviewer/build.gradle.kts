plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 3

    deeplink {
        path("/episode/..*")
        path("/volume/..*")
    }
}
