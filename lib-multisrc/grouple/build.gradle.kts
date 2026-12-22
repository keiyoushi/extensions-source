plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 48

    deeplink {
        path("/..*")
    }
}
