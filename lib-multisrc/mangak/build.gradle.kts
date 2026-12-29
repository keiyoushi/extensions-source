plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 16

    deeplink {
        path("/..*")
    }
}
