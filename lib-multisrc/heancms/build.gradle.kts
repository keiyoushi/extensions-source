plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 34

    deeplink {
        path("/.*/..*")
    }
}
