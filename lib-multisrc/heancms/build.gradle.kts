plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 36

    deeplink {
        path("/.*/..*")
    }
}
