plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 8

    deeplink {
        path("/content/..*")
    }
}
