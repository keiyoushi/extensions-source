plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 35

    deeplink {
        path("/.*/..*")
    }
}
