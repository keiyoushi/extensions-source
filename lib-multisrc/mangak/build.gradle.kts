plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 15

    deeplink {
        path("/..*")
    }
}
