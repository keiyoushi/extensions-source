plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 46

    deeplink {
        path("/..*")
    }
}
