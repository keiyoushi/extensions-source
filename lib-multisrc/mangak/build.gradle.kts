plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 14

    deeplink {
        path("/..*")
    }
}
