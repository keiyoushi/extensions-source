plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 9

    deeplink {
        path("/content/..*")
    }
}
