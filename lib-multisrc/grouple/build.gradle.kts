plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 45

    deeplink {
        path("/..*")
    }
}
