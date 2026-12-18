plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 47

    deeplink {
        path("/..*")
    }
}
